package com.bookshop.services;

import com.bookshop.auth.AuthController;
import com.bookshop.auth.CredentialStoreService;
import com.bookshop.auth.UserAccount;
import com.sap.cds.CdsResult;
import com.sap.cds.ql.CQL;
import com.sap.cds.ql.Expand;
import com.sap.cds.ql.Insert;
import com.sap.cds.ql.Predicate;
import com.sap.cds.ql.RefBuilder;
import com.sap.cds.ql.Select;
import com.sap.cds.ql.StructuredTypeRef;
import com.sap.cds.ql.Update;
import com.sap.cds.ql.cqn.CqnAnalyzer;
import com.sap.cds.ql.cqn.CqnExpand;
import com.sap.cds.ql.cqn.CqnPredicate;
import com.sap.cds.ql.cqn.CqnSelect;
import com.sap.cds.ql.cqn.CqnSelectListItem;
import com.sap.cds.ql.cqn.Modifier;
import com.sap.cds.reflect.CdsEntity;
import com.sap.cds.reflect.CdsModel;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.EventContext;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.persistence.PersistenceService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Shared domain operations for inventory management, user-scoped orders, invoice lifecycle, tracking, and support requests.
 */
@Service
public class BookshopDomainService {

    private static final AtomicInteger INVOICE_SEQ = new AtomicInteger(101);
    private static final Set<String> ALLOWED_TRACKING_STATUSES = Set.of(
        "ORDER_PLACED", "PACKED", "SHIPPED", "OUT_FOR_DELIVERY", "DELIVERED"
    );
    private static final Set<String> ALLOWED_SUPPORT_STATUSES = Set.of(
        "OPEN", "IN_PROGRESS", "RESOLVED"
    );

    private final PersistenceService db;

    public BookshopDomainService(PersistenceService db) {
        this.db = db;
    }

    public record OrderOwnerContext(
        String username,
        String customerName,
        String deliveryAddress,
        String deliveryZone,
        String paymentTerms,
        String customerReference
    ) {
        public static OrderOwnerContext fromSession(CredentialStoreService credentialStore) {
            if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
                HttpSession session = attrs.getRequest().getSession(false);
                if (session != null && session.getAttribute(AuthController.SESSION_USER) != null) {
                    String username = session.getAttribute(AuthController.SESSION_USER).toString();
                    Object fullNameAttr = session.getAttribute(AuthController.SESSION_FULLNAME);
                    String fullName = fullNameAttr != null ? fullNameAttr.toString() : username;
                    String addr = "";
                    String zone = "Standard Delivery";
                    if (credentialStore != null) {
                        try {
                            Optional<UserAccount> accOpt = credentialStore.findByUsername(username);
                            if (accOpt.isPresent()) {
                                UserAccount acc = accOpt.get();
                                fullName = acc.fullName() != null && !acc.fullName().isBlank() ? acc.fullName() : username;
                                addr = formatAccountAddress(acc);
                                if (acc.city() != null && !acc.city().isBlank()) {
                                    zone = acc.city().trim();
                                }
                            }
                        } catch (Exception ignored) {
                            // Fall back cleanly to session attributes
                        }
                    }
                    return new OrderOwnerContext(username, fullName, addr, zone, "Immediate Payment", username);
                }
            }
            return new OrderOwnerContext("system", "Store Customer", "", "Standard Delivery", "Immediate Payment", "system");
        }

        private static String formatAccountAddress(UserAccount acc) {
            List<String> parts = new ArrayList<>();
            if (acc.address() != null && !acc.address().isBlank()) { parts.add(acc.address().trim()); }
            if (acc.city() != null && !acc.city().isBlank()) { parts.add(acc.city().trim()); }
            if (acc.postalCode() != null && !acc.postalCode().isBlank()) { parts.add(acc.postalCode().trim()); }
            return String.join(", ", parts);
        }
    }

    public Map<String, Object> reserveBookAndPrepareOrder(CdsModel model, UUID bookId, int quantity) {
        return reserveBookAndPrepareOrder(model, bookId, quantity, null);
    }

    public Map<String, Object> reserveBookAndPrepareOrder(CdsModel model, UUID bookId, int quantity, OrderOwnerContext owner) {
        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");

        Select<?> selectBooks = Select.from(booksEntity)
            .columns(b -> b.get("ID"), b -> b.get("stock"), b -> b.get("title"), b -> b.get("price"), b -> b.get("currency"))
            .byId(bookId);

        Map<String, Object> book = db.run(selectBooks).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Book not found: " + bookId)
        );

        int currentStock = intField(book.get("stock"));
        String bookTitle = (String) book.get("title");
        Number price = (Number) book.get("price");
        if (price == null) {
            throw new ServiceException(ErrorStatuses.SERVER_ERROR, "Book price is missing: " + bookId);
        }

        if (currentStock < quantity) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST,
                String.format("Insufficient stock for book '%s'. Available: %d, Requested: %d",
                    bookTitle, currentStock, quantity)
            );
        }

        db.run(Update.entity(booksEntity).data(Map.of("stock", currentStock - quantity)).byId(bookId));

        BigDecimal unitPrice = (price instanceof BigDecimal)
            ? (BigDecimal) price
            : BigDecimal.valueOf(price.doubleValue());
        BigDecimal totalAmount = unitPrice.multiply(BigDecimal.valueOf(quantity));
        String currency = book.get("currency") != null ? book.get("currency").toString() : "EUR";

        OrderOwnerContext resolved = owner != null ? owner : OrderOwnerContext.fromSession(null);

        Map<String, Object> orderData = new HashMap<>();
        orderData.put("book_ID", bookId.toString());
        orderData.put("quantity", quantity);
        orderData.put("totalAmount", totalAmount);
        orderData.put("currency", currency);
        orderData.put("status", "CONFIRMED");
        orderData.put("createdBy", resolved.username());
        orderData.put("customerName", resolved.customerName());
        orderData.put("deliveryAddress", resolved.deliveryAddress());
        orderData.put("deliveryZone", resolved.deliveryZone());
        orderData.put("paymentTerms", resolved.paymentTerms());
        orderData.put("customerReference", resolved.customerReference());
        orderData.put("invoiceStatus", "NOT_GENERATED");
        orderData.put("trackingNumber", generateTrackingNumber());
        orderData.put("trackingStatus", "ORDER_PLACED");
        orderData.put("trackingUpdatedAt", Instant.now());
        orderData.put("trackingNote", "Order confirmed and awaiting packing.");
        return orderData;
    }

    public Map<String, Object> createOrder(CdsModel model, UUID bookId, int quantity) {
        return createOrder(model, bookId, quantity, null);
    }

    public Map<String, Object> createOrder(CdsModel model, UUID bookId, int quantity, OrderOwnerContext owner) {
        Map<String, Object> orderData = reserveBookAndPrepareOrder(model, bookId, quantity, owner);
        CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");
        CdsResult<?> insertResult = db.run(Insert.into(ordersEntity).entry(orderData));
        return insertResult.first()
            .<Map<String, Object>>map(HashMap::new)
            .orElse(orderData);
    }

    public Map<String, Object> increaseStock(CdsModel model, UUID bookId, int addQuantity) {
        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");
        CdsEntity catalogBooksEntity = getRequiredEntity(model, "bookshop.CatalogService.Books", "Catalog Books entity not found");

        Select<?> selectBook = Select.from(booksEntity)
            .columns(b -> b.get("ID"), b -> b.get("title"), b -> b.get("stock"))
            .byId(bookId);

        Map<String, Object> book = db.run(selectBook).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Book not found: " + bookId)
        );

        int currentStock = intField(book.get("stock"));
        int updatedStock = currentStock + addQuantity;
        db.run(Update.entity(booksEntity).data(Map.of("stock", updatedStock)).byId(bookId));

        return db.run(Select.from(catalogBooksEntity).byId(bookId)).first()
            .<Map<String, Object>>map(HashMap::new)
            .orElseThrow(() -> new ServiceException(ErrorStatuses.NOT_FOUND, "Book not found after update: " + bookId));
    }

    public void cancelOrder(CdsModel model, UUID orderId) {
        CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");
        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");

        Select<?> selectOrder = Select.from(ordersEntity)
            .columns(o -> o.get("ID"), o -> o.get("book_ID"), o -> o.get("quantity"), o -> o.get("status"), o -> o.get("invoiceStatus"))
            .byId(orderId);

        Map<String, Object> order = db.run(selectOrder).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Order not found: " + orderId)
        );

        if ("CANCELLED".equals(order.get("status"))) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Order is already cancelled");
        }

        UUID bookId = UUID.fromString(order.get("book_ID").toString());
        int quantity = intField(order.get("quantity"));

        Select<?> selectBook = Select.from(booksEntity)
            .columns(b -> b.get("ID"), b -> b.get("stock"))
            .byId(bookId);

        Map<String, Object> book = db.run(selectBook).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Associated book not found: " + bookId)
        );

        int currentStock = intField(book.get("stock"));
        db.run(Update.entity(booksEntity).data(Map.of("stock", currentStock + quantity)).byId(bookId));

        Map<String, Object> orderUpdates = new HashMap<>();
        orderUpdates.put("status", "CANCELLED");
        orderUpdates.put("trackingStatus", "CANCELLED");
        orderUpdates.put("trackingUpdatedAt", Instant.now());
        orderUpdates.put("trackingNote", "Order cancelled and stock restored.");
        if ("ISSUED".equals(order.get("invoiceStatus"))) {
            orderUpdates.put("invoiceStatus", "VOIDED");
        }
        db.run(Update.entity(ordersEntity).data(orderUpdates).byId(orderId));
        recalculateBookRating(model, bookId);
    }

    public Map<String, Object> updateOrderTracking(
        CdsModel model,
        UUID orderId,
        String rawTrackingStatus,
        String rawNote
    ) {
        String trackingStatus = rawTrackingStatus != null ? rawTrackingStatus.trim().toUpperCase() : "";
        if (!ALLOWED_TRACKING_STATUSES.contains(trackingStatus)) {
            throw new ServiceException(
                ErrorStatuses.BAD_REQUEST,
                "Invalid tracking status. Allowed: ORDER_PLACED, PACKED, SHIPPED, OUT_FOR_DELIVERY, DELIVERED."
            );
        }

        CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");
        CdsEntity catalogOrdersView = getRequiredEntity(model, "bookshop.CatalogService.Orders", "Catalog Orders view not found");

        Map<String, Object> order = db.run(Select.from(ordersEntity).byId(orderId)).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Order not found: " + orderId)
        );
        if ("CANCELLED".equals(order.get("status"))) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Cannot update tracking for a cancelled order.");
        }

        Map<String, Object> updates = new HashMap<>();
        updates.put("trackingStatus", trackingStatus);
        updates.put("trackingUpdatedAt", Instant.now());
        if (order.get("trackingNumber") == null || order.get("trackingNumber").toString().isBlank()) {
            updates.put("trackingNumber", generateTrackingNumber());
        }
        String note = rawNote != null ? rawNote.trim() : "";
        if (!note.isEmpty()) {
            updates.put("trackingNote", note.length() > 255 ? note.substring(0, 255) : note);
        } else {
            updates.put("trackingNote", defaultTrackingNote(trackingStatus));
        }

        db.run(Update.entity(ordersEntity).data(updates).byId(orderId));

        Map<String, Object> refreshed = db.run(Select.from(catalogOrdersView).byId(orderId)).first()
            .<Map<String, Object>>map(HashMap::new)
            .orElse(new HashMap<>(order));
        attachBookSummary(model, refreshed);
        return refreshed;
    }

    public void prepareSupportRequest(
        CdsModel model,
        Map<String, Object> data,
        CredentialStoreService credentialStore
    ) {
        String message = data.get("message") != null ? data.get("message").toString().trim() : "";
        if (message.isEmpty()) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Please describe your issue or requirement.");
        }
        if (message.length() > 1000) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Message must be 1000 characters or fewer.");
        }

        String issueType = data.get("issueType") != null && !data.get("issueType").toString().isBlank()
            ? data.get("issueType").toString().trim()
            : "General Inquiry";
        String subject = data.get("subject") != null && !data.get("subject").toString().isBlank()
            ? data.get("subject").toString().trim()
            : issueType;
        if (subject.length() > 150) {
            subject = subject.substring(0, 150);
        }

        OrderOwnerContext owner = OrderOwnerContext.fromSession(credentialStore);
        String email = "";
        String phone = "";
        String addr = owner.deliveryAddress();
        if (credentialStore != null) {
            try {
                Optional<UserAccount> accOpt = credentialStore.findByUsername(owner.username());
                if (accOpt.isPresent()) {
                    UserAccount acc = accOpt.get();
                    email = acc.email() != null ? acc.email().trim() : "";
                    phone = acc.phone() != null ? acc.phone().trim() : "";
                    addr = OrderOwnerContext.formatAccountAddress(acc);
                }
            } catch (Exception ignored) {
                // Keep defaults cleanly
            }
        }

        data.put("createdBy", owner.username());
        data.put("customerName", owner.customerName());
        data.put("customerEmail", email);
        data.put("customerPhone", phone);
        data.put("customerAddr", addr);
        data.put("issueType", issueType.length() > 50 ? issueType.substring(0, 50) : issueType);
        data.put("subject", subject);
        data.put("message", message);
        data.put("status", "OPEN");
        data.put("staffResponse", "");
        Instant now = Instant.now();
        data.put("createdAt", now);
        data.put("updatedAt", now);

        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");
        Object rawOrderId = data.get("order_ID");
        Object rawBookId = data.get("book_ID");

        if (rawOrderId != null && !rawOrderId.toString().isBlank()) {
            UUID orderId = parseUuid(rawOrderId, "Order ID");
            CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");
            Map<String, Object> order = db.run(Select.from(ordersEntity).byId(orderId)).first().orElseThrow(
                () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Order not found: " + orderId)
            );
            String createdBy = order.get("createdBy") != null ? order.get("createdBy").toString() : "";
            if (!"system".equals(owner.username()) && !createdBy.equalsIgnoreCase(owner.username())) {
                throw new ServiceException(ErrorStatuses.FORBIDDEN, "You can only link your own orders to a support request.");
            }
            data.put("order_ID", orderId.toString());
            data.put("orderQty", intField(order.get("quantity")));
            data.put("orderTotal", decimalField(order.get("totalAmount")));
            data.put("orderCurrency", order.get("currency") != null ? order.get("currency").toString() : "EUR");
            data.put("trackingNumber", order.get("trackingNumber") != null ? order.get("trackingNumber").toString() : "");
            if (order.get("book_ID") != null) {
                UUID bookId = UUID.fromString(order.get("book_ID").toString());
                data.put("book_ID", bookId.toString());
                db.run(Select.from(booksEntity).byId(bookId)).first().ifPresent(book -> {
                    data.put("productTitle", book.get("title"));
                    data.put("productAuthor", book.get("author"));
                });
            }
            if ((data.get("customerAddr") == null || data.get("customerAddr").toString().isBlank())
                && order.get("deliveryAddress") != null) {
                data.put("customerAddr", order.get("deliveryAddress").toString());
            }
        } else if (rawBookId != null && !rawBookId.toString().isBlank()) {
            UUID bookId = parseUuid(rawBookId, "Book ID");
            Map<String, Object> book = db.run(Select.from(booksEntity).byId(bookId)).first().orElseThrow(
                () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Book not found: " + bookId)
            );
            data.put("book_ID", bookId.toString());
            data.put("productTitle", book.get("title"));
            data.put("productAuthor", book.get("author"));
            data.remove("order_ID");
        } else {
            data.remove("order_ID");
            data.remove("book_ID");
        }
    }

    public Map<String, Object> respondSupportRequest(
        CdsModel model,
        UUID requestId,
        String rawStatus,
        String rawResponse
    ) {
        String status = rawStatus != null ? rawStatus.trim().toUpperCase() : "";
        if (!ALLOWED_SUPPORT_STATUSES.contains(status)) {
            throw new ServiceException(
                ErrorStatuses.BAD_REQUEST,
                "Invalid support status. Allowed: OPEN, IN_PROGRESS, RESOLVED."
            );
        }

        CdsEntity supportEntity = getRequiredEntity(model, "bookshop.SupportRequests", "SupportRequests entity not found");
        CdsEntity catalogSupportView = getRequiredEntity(
            model, "bookshop.CatalogService.SupportRequests", "Catalog SupportRequests view not found"
        );

        Map<String, Object> existing = db.run(Select.from(supportEntity).byId(requestId)).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Support request not found: " + requestId)
        );

        String responseText = rawResponse != null ? rawResponse.trim() : "";
        if (responseText.length() > 1000) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Response must be 1000 characters or fewer.");
        }

        Map<String, Object> updates = new HashMap<>();
        updates.put("status", status);
        updates.put("staffResponse", responseText);
        updates.put("updatedAt", Instant.now());
        db.run(Update.entity(supportEntity).data(updates).byId(requestId));

        return db.run(Select.from(catalogSupportView).byId(requestId)).first()
            .<Map<String, Object>>map(HashMap::new)
            .orElse(new HashMap<>(existing));
    }

    private static String generateTrackingNumber() {
        return "TRK-" + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    }

    private static String defaultTrackingNote(String trackingStatus) {
        return switch (trackingStatus) {
            case "ORDER_PLACED" -> "Order confirmed and awaiting packing.";
            case "PACKED" -> "Books have been packed and ready for dispatch.";
            case "SHIPPED" -> "Order has been shipped from the warehouse.";
            case "OUT_FOR_DELIVERY" -> "Courier is out for delivery.";
            case "DELIVERED" -> "Order delivered to the customer.";
            default -> "";
        };
    }

    public Map<String, Object> rateOrder(
        CdsModel model,
        UUID orderId,
        int rating,
        String requesterUsername,
        String returnViewEntity
    ) {
        if (rating < 1 || rating > 5) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Rating must be between 1 and 5");
        }
        CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");
        CdsEntity returnEntity = getRequiredEntity(model, returnViewEntity, "Orders service view not found");

        Map<String, Object> order = db.run(Select.from(ordersEntity).byId(orderId)).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Order not found: " + orderId)
        );

        String createdBy = order.get("createdBy") != null ? order.get("createdBy").toString() : "";
        if (requesterUsername != null && !createdBy.equalsIgnoreCase(requesterUsername)) {
            throw new ServiceException(ErrorStatuses.FORBIDDEN, "You can only rate your own orders.");
        }

        if ("CANCELLED".equals(order.get("status"))) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Cannot rate a cancelled order.");
        }

        db.run(Update.entity(ordersEntity).data(Map.of("customerRating", rating)).byId(orderId));

        UUID bookId = UUID.fromString(order.get("book_ID").toString());
        recalculateBookRating(model, bookId);

        Map<String, Object> updated = db.run(Select.from(returnEntity).byId(orderId)).first()
            .<Map<String, Object>>map(HashMap::new)
            .orElse(new HashMap<>(order));
        updated.put("customerRating", rating);
        attachBookSummary(model, updated);
        return updated;
    }

    public Map<String, Object> recalculateBookRating(CdsModel model, UUID bookId) {
        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");
        CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");

        Select<?> selectBook = Select.from(booksEntity)
            .columns(b -> b.get("ID"), b -> b.get("baseRating"), b -> b.get("baseRatingCount"))
            .byId(bookId);

        Map<String, Object> book = db.run(selectBook).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Book not found: " + bookId)
        );

        int baseCount = Math.max(0, intField(book.get("baseRatingCount")));
        BigDecimal baseRating = decimalField(book.get("baseRating"));
        BigDecimal totalSum = baseCount > 0
            ? baseRating.multiply(BigDecimal.valueOf(baseCount))
            : BigDecimal.ZERO;
        int totalCount = baseCount;

        Select<?> selectOrders = Select.from(ordersEntity)
            .columns(o -> o.get("customerRating"), o -> o.get("status"))
            .where(o -> o.get("book_ID").eq(bookId.toString()));

        for (Map<String, Object> row : db.run(selectOrders)) {
            if ("CANCELLED".equals(row.get("status"))) {
                continue;
            }
            Object ratingObj = row.get("customerRating");
            if (ratingObj instanceof Number n) {
                int r = n.intValue();
                if (r >= 1 && r <= 5) {
                    totalSum = totalSum.add(BigDecimal.valueOf(r));
                    totalCount++;
                }
            }
        }

        BigDecimal avgRating = totalCount > 0
            ? totalSum.divide(BigDecimal.valueOf(totalCount), 2, RoundingMode.HALF_UP)
            : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);

        Map<String, Object> ratingUpdate = Map.of(
            "rating", avgRating,
            "ratingCount", totalCount
        );
        db.run(Update.entity(booksEntity).data(ratingUpdate).byId(bookId));
        return ratingUpdate;
    }

    public Map<String, Object> generateInvoice(
        CdsModel model,
        UUID orderId,
        String requesterUsername,
        boolean enforceOwnership,
        Map<String, String> overrides
    ) {
        CdsEntity ordersEntity = getRequiredEntity(model, "bookshop.Orders", "Orders entity not found");
        CdsEntity customerOrdersView = getRequiredEntity(model, "bookshop.CustomerService.Orders", "Customer Orders view not found");

        Map<String, Object> order = db.run(Select.from(ordersEntity).byId(orderId)).first().orElseThrow(
            () -> new ServiceException(ErrorStatuses.NOT_FOUND, "Order not found: " + orderId)
        );

        String createdBy = order.get("createdBy") != null ? order.get("createdBy").toString() : "";
        if (enforceOwnership && requesterUsername != null && !createdBy.equalsIgnoreCase(requesterUsername)) {
            throw new ServiceException(ErrorStatuses.FORBIDDEN, "You can only access invoices for your own orders.");
        }

        String status = order.get("status") != null ? order.get("status").toString() : "";
        if ("CANCELLED".equals(status) && !"VOIDED".equals(order.get("invoiceStatus"))) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Cannot generate an invoice for a cancelled order.");
        }

        Map<String, Object> updates = new HashMap<>();
        if (overrides != null) {
            putIfPresent(updates, "deliveryAddress", overrides.get("deliveryAddress"));
            putIfPresent(updates, "deliveryZone", overrides.get("deliveryZone"));
            putIfPresent(updates, "paymentTerms", overrides.get("paymentTerms"));
            putIfPresent(updates, "customerReference", overrides.get("customerReference"));
        }

        Object existingNo = order.get("invoiceNumber");
        if (existingNo == null || existingNo.toString().isBlank()) {
            int seq = INVOICE_SEQ.getAndIncrement();
            updates.put("invoiceNumber", String.format("9000%04d", seq));
            updates.put("deliveryNoteNo", String.format("8000%04d", seq));
            updates.put("invoicedAt", Instant.now());
            updates.put("invoiceStatus", "CANCELLED".equals(status) ? "VOIDED" : "ISSUED");
        }

        if (!updates.isEmpty()) {
            db.run(Update.entity(ordersEntity).data(updates).byId(orderId));
        }

        Map<String, Object> refreshed = db.run(Select.from(customerOrdersView).byId(orderId)).first()
            .<Map<String, Object>>map(HashMap::new)
            .orElse(new HashMap<>(order));
        attachBookSummary(model, refreshed);
        return refreshed;
    }

    public List<Map<String, Object>> getUserOrdersForInvoices(CdsModel model, String username) {
        CdsEntity customerOrdersView = getRequiredEntity(model, "bookshop.CustomerService.Orders", "Customer Orders view not found");
        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");

        Map<String, Map<String, Object>> booksById = new HashMap<>();
        db.run(Select.from(booksEntity)).forEach(row -> {
            if (row.get("ID") != null) {
                booksById.put(row.get("ID").toString(), new HashMap<>(row));
            }
        });

        Select<?> query = Select.from(customerOrdersView)
            .where(o -> o.get("createdBy").eq(username))
            .orderBy(o -> o.get("orderDate").desc());

        List<Map<String, Object>> results = new ArrayList<>();
        db.run(query).forEach(row -> {
            Map<String, Object> item = new HashMap<>(row);
            Object bookIdObj = item.get("book_ID");
            if (bookIdObj != null && booksById.containsKey(bookIdObj.toString())) {
                item.put("book", booksById.get(bookIdObj.toString()));
            }
            results.add(item);
        });
        return results;
    }

    public Map<String, Object> prepareInvoicePdfPayload(
        CdsModel model,
        UUID orderId,
        String requesterUsername,
        CredentialStoreService credentialStore
    ) {
        Map<String, Object> order = generateInvoice(model, orderId, requesterUsername, true, null);
        attachBookSummary(model, order);

        Object bookObj = order.get("book");
        if (bookObj instanceof Map<?, ?> bookMap) {
            order.put("bookTitle", bookMap.get("title"));
            order.put("bookAuthor", bookMap.get("author"));
            order.put("unitPrice", bookMap.get("price"));
        }

        if (credentialStore != null && requesterUsername != null) {
            try {
                Optional<UserAccount> accOpt = credentialStore.findByUsername(requesterUsername);
                if (accOpt.isPresent()) {
                    UserAccount acc = accOpt.get();
                    if (acc.fullName() != null && !acc.fullName().isBlank()) {
                        order.put("customerName", acc.fullName());
                    }
                    order.put("phone", acc.phone());
                    order.put("email", acc.email());
                    String profileAddr = OrderOwnerContext.formatAccountAddress(acc);
                    if (!profileAddr.isBlank()) {
                        order.put("customerAddress", profileAddr);
                        if (order.get("deliveryAddress") == null || order.get("deliveryAddress").toString().isBlank()) {
                            order.put("deliveryAddress", profileAddr);
                        }
                    }
                }
            } catch (Exception ignored) {
                // Keep order snapshot values cleanly
            }
        }
        return order;
    }

    private void attachBookSummary(CdsModel model, Map<String, Object> orderRow) {
        Object bookIdObj = orderRow.get("book_ID");
        if (bookIdObj == null) {
            return;
        }
        CdsEntity booksEntity = getRequiredEntity(model, "bookshop.Books", "Books entity not found");
        UUID bookId = UUID.fromString(bookIdObj.toString());
        db.run(Select.from(booksEntity).byId(bookId)).first().ifPresent(bookRow ->
            orderRow.put("book", new HashMap<>(bookRow))
        );
    }

    private static void putIfPresent(Map<String, Object> target, String key, String val) {
        if (val != null && !val.isBlank()) {
            target.put(key, val.trim());
        }
    }

    public static UUID extractBoundEntityId(EventContext context, Object explicitId, String label) {
        Object idObj = explicitId;
        if (idObj == null && context.get("cqn") instanceof CqnSelect cqnSelect) {
            idObj = CqnAnalyzer.create(context.getModel()).analyze(cqnSelect).targetKeys().get("ID");
        }
        return parseUuid(idObj, label);
    }

    public static UUID parseUuid(Object value, String label) {
        if (value == null) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, label + " is required");
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException e) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Invalid " + label.toLowerCase() + " format");
        }
    }

    public static int parsePositiveInt(Object value, String label) {
        int parsed = parseNonNegativeInt(value, label);
        if (parsed <= 0) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, label + " must be greater than zero");
        }
        return parsed;
    }

    public static int parseRating(Object value) {
        int parsed = parsePositiveInt(value, "Rating");
        if (parsed < 1 || parsed > 5) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Rating must be between 1 and 5");
        }
        return parsed;
    }

    public static int parseNonNegativeInt(Object value, String label) {
        if (value == null) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, label + " is required");
        }
        int parsed;
        try {
            parsed = Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Invalid " + label.toLowerCase() + " format");
        }
        if (parsed < 0) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, label + " cannot be negative");
        }
        return parsed;
    }

    public static String currentSessionUsername() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attrs) {
            HttpSession session = attrs.getRequest().getSession(false);
            if (session != null && session.getAttribute(AuthController.SESSION_USER) != null) {
                return session.getAttribute(AuthController.SESSION_USER).toString();
            }
        }
        return null;
    }

    public static CqnSelect scopeOrdersByCurrentUser(CqnSelect cqn, String username) {
        Predicate ownerFilter = CQL.get("createdBy").eq(username);
        Optional<CqnPredicate> existingWhere = cqn.where();
        CqnPredicate combined = existingWhere.isPresent()
            ? CQL.and(existingWhere.get(), ownerFilter)
            : ownerFilter;
        return Select.copy(cqn).where(combined);
    }

    public static CqnSelect scopeExpandedOrdersByCurrentUser(CqnSelect cqn, String username) {
        return CQL.copy(cqn, new Modifier() {
            @Override
            public CqnSelectListItem expand(CqnExpand expand) {
                if ("orders".equals(expand.ref().lastSegment())) {
                    RefBuilder<StructuredTypeRef> ref = CQL.copy(expand.ref());
                    RefBuilder.RefSegment target = ref.targetSegment();
                    Predicate ownerFilter = CQL.get("createdBy").eq(username);
                    Optional<CqnPredicate> existingFilter = target.filter();
                    target.filter(existingFilter.isPresent()
                        ? CQL.and(existingFilter.get(), ownerFilter)
                        : ownerFilter);

                    Expand<?> filtered = expand.items().isEmpty()
                        ? CQL.to(ref.segments()).expand()
                        : CQL.to(ref.segments()).expand(expand.items());
                    if (!expand.orderBy().isEmpty()) {
                        filtered = filtered.orderBy(expand.orderBy());
                    }
                    if (expand.hasLimit()) {
                        filtered = filtered.limit(expand.top(), Math.max(0L, expand.skip()));
                    }
                    if (expand.hasInlineCount()) {
                        filtered = filtered.inlineCount(true);
                    }
                    if (expand.alias().isPresent()) {
                        filtered = filtered.as(expand.alias().get());
                    }
                    return filtered;
                }
                return expand;
            }
        });
    }

    private static CdsEntity getRequiredEntity(CdsModel model, String entityName, String errorMessage) {
        CdsEntity entity = model.getEntity(entityName);
        if (entity == null) {
            throw new ServiceException(ErrorStatuses.SERVER_ERROR, errorMessage);
        }
        return entity;
    }

    private static int intField(Object value) {
        return value instanceof Number n ? n.intValue() : 0;
    }

    private static BigDecimal decimalField(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        if (value != null) {
            try {
                return new BigDecimal(value.toString().trim());
            } catch (NumberFormatException ignored) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
    }
}
