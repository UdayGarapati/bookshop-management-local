package com.bookshop.services;

import com.bookshop.auth.CredentialStoreService;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.EventContext;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.cds.CdsCreateEventContext;
import com.sap.cds.services.cds.CdsReadEventContext;
import com.sap.cds.services.cds.CdsUpdateEventContext;
import com.sap.cds.services.cds.CqnService;
import com.sap.cds.services.handler.EventHandler;
import com.sap.cds.services.handler.annotations.Before;
import com.sap.cds.services.handler.annotations.On;
import com.sap.cds.services.handler.annotations.ServiceName;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

/**
 * Staff/User service handler supporting full inventory stock adjustments, order lifecycle, and invoice generation.
 */
@Component
@ServiceName("bookshop.CatalogService")
public class OrderServiceHandler implements EventHandler {

    private final BookshopDomainService domain;
    private final CredentialStoreService credentialStore;

    public OrderServiceHandler(BookshopDomainService domain, CredentialStoreService credentialStore) {
        this.domain = domain;
        this.credentialStore = credentialStore;
    }

    @Before(event = CqnService.EVENT_READ, entity = "bookshop.CatalogService.Books")
    public void scopeExpandedOrdersToCurrentUser(CdsReadEventContext context) {
        String username = BookshopDomainService.currentSessionUsername();
        if (username == null) {
            return;
        }
        context.setCqn(BookshopDomainService.scopeExpandedOrdersByCurrentUser(context.getCqn(), username));
    }

    @Before(event = CqnService.EVENT_UPDATE, entity = "bookshop.CatalogService.Books")
    public void validateBookStockUpdate(CdsUpdateEventContext context) {
        var entries = context.getCqn().entries();
        if (entries.isEmpty()) {
            return;
        }
        Map<String, Object> data = entries.get(0);
        if (data.containsKey("stock")) {
            BookshopDomainService.parseNonNegativeInt(data.get("stock"), "Available Stock");
        }
    }

    @Before(event = CqnService.EVENT_CREATE, entity = "bookshop.CatalogService.Orders")
    @Transactional
    public void validateAndReduceStock(CdsCreateEventContext context) {
        var entries = context.getCqn().entries();
        if (entries.isEmpty()) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Order payload is missing");
        }
        Map<String, Object> data = entries.get(0);
        UUID bookId = BookshopDomainService.parseUuid(data.get("book_ID"), "Book ID");
        int quantity = BookshopDomainService.parsePositiveInt(data.get("quantity"), "Quantity");

        BookshopDomainService.OrderOwnerContext owner = BookshopDomainService.OrderOwnerContext.fromSession(credentialStore);
        Map<String, Object> prepared = domain.reserveBookAndPrepareOrder(context.getModel(), bookId, quantity, owner);
        data.put("totalAmount", prepared.get("totalAmount"));
        data.put("currency", prepared.get("currency"));
        data.put("status", prepared.get("status"));
        data.put("createdBy", prepared.get("createdBy"));
        data.put("customerName", prepared.get("customerName"));
        data.put("deliveryAddress", prepared.get("deliveryAddress"));
        data.put("deliveryZone", prepared.get("deliveryZone"));
        data.put("paymentTerms", prepared.get("paymentTerms"));
        data.put("customerReference", prepared.get("customerReference"));
        data.put("invoiceStatus", prepared.get("invoiceStatus"));
        data.put("trackingNumber", prepared.get("trackingNumber"));
        data.put("trackingStatus", prepared.get("trackingStatus"));
        data.put("trackingUpdatedAt", prepared.get("trackingUpdatedAt"));
        data.put("trackingNote", prepared.get("trackingNote"));
    }

    @On(event = "increaseStock", entity = "bookshop.CatalogService.Books")
    @Transactional
    public void increaseStock(EventContext context) {
        UUID bookId = BookshopDomainService.extractBoundEntityId(context, null, "Book ID");
        int addQuantity = BookshopDomainService.parsePositiveInt(context.get("quantity"), "Quantity to Add");

        Map<String, Object> updatedBook = domain.increaseStock(context.getModel(), bookId, addQuantity);
        context.getMessages().success(
            String.format("Added %d unit(s) to '%s'. Updated stock: %s.",
                addQuantity, updatedBook.get("title"), updatedBook.get("stock"))
        );
        context.put("result", updatedBook);
        context.setCompleted();
    }

    @On(event = "orderBook", entity = "bookshop.CatalogService.Books")
    @Transactional
    public void orderBook(EventContext context) {
        UUID bookId = BookshopDomainService.extractBoundEntityId(context, null, "Book ID");
        int quantity = BookshopDomainService.parsePositiveInt(context.get("quantity"), "Quantity");

        BookshopDomainService.OrderOwnerContext owner = BookshopDomainService.OrderOwnerContext.fromSession(credentialStore);
        Map<String, Object> createdOrder = domain.createOrder(context.getModel(), bookId, quantity, owner);
        context.getMessages().success(
            String.format("Order confirmed for %d unit(s) (Total: %s %s).",
                quantity, createdOrder.get("totalAmount"), createdOrder.get("currency"))
        );
        context.put("result", createdOrder);
        context.setCompleted();
    }

    @On(event = "cancelOrder", entity = "bookshop.CatalogService.Orders")
    @Transactional
    public void cancelOrder(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, context.get("order_ID"), "Order ID");
        domain.cancelOrder(context.getModel(), orderId);
        context.getMessages().success("Order cancelled and stock restored.");
        context.setCompleted();
    }

    @On(event = "generateInvoice", entity = "bookshop.CatalogService.Orders")
    @Transactional
    public void generateInvoice(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, null, "Order ID");
        BookshopDomainService.OrderOwnerContext owner = BookshopDomainService.OrderOwnerContext.fromSession(credentialStore);
        Map<String, Object> invoiced = domain.generateInvoice(context.getModel(), orderId, owner.username(), false, null);
        context.put("result", invoiced);
        context.setCompleted();
    }

    @On(event = "rateOrder", entity = "bookshop.CatalogService.Orders")
    @Transactional
    public void rateOrder(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, null, "Order ID");
        int rating = BookshopDomainService.parseRating(context.get("rating"));
        String username = BookshopDomainService.currentSessionUsername();
        Map<String, Object> rated = domain.rateOrder(
            context.getModel(), orderId, rating, username, "bookshop.CatalogService.Orders"
        );
        context.getMessages().success(String.format("Rating saved (%d / 5). Book rating updated.", rating));
        context.put("result", rated);
        context.setCompleted();
    }

    @On(event = "updateTracking", entity = "bookshop.CatalogService.Orders")
    @Transactional
    public void updateTracking(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, null, "Order ID");
        String status = context.get("trackingStatus") != null ? context.get("trackingStatus").toString() : "";
        String note = context.get("trackingNote") != null ? context.get("trackingNote").toString() : "";
        Map<String, Object> updated = domain.updateOrderTracking(context.getModel(), orderId, status, note);
        context.getMessages().success("Order tracking updated to " + status + ".");
        context.put("result", updated);
        context.setCompleted();
    }

    @On(event = "respondSupportRequest", entity = "bookshop.CatalogService.SupportRequests")
    @Transactional
    public void respondSupportRequest(EventContext context) {
        UUID requestId = BookshopDomainService.extractBoundEntityId(context, null, "Request ID");
        String status = context.get("status") != null ? context.get("status").toString() : "";
        String response = context.get("staffResponse") != null ? context.get("staffResponse").toString() : "";
        Map<String, Object> updated = domain.respondSupportRequest(context.getModel(), requestId, status, response);
        context.getMessages().success("Support request updated.");
        context.put("result", updated);
        context.setCompleted();
    }
}
