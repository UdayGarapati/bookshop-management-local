package com.bookshop.services;

import com.bookshop.auth.CredentialStoreService;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.EventContext;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.cds.CdsCreateEventContext;
import com.sap.cds.services.cds.CdsReadEventContext;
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
 * Customer-facing service handler supporting book browsing, user-scoped
 * ordering, cancellation, and invoice generation.
 */
@Component
@ServiceName("bookshop.CustomerService")
public class CustomerServiceHandler implements EventHandler {

    private final BookshopDomainService domain;
    private final CredentialStoreService credentialStore;

    public CustomerServiceHandler(BookshopDomainService domain, CredentialStoreService credentialStore) {
        this.domain = domain;
        this.credentialStore = credentialStore;
    }

    @Before(event = CqnService.EVENT_READ, entity = "bookshop.CustomerService.Books")
    public void scopeExpandedOrdersToCurrentUser(CdsReadEventContext context) {
        String username = BookshopDomainService.currentSessionUsername();
        if (username == null) {
            return;
        }
        context.setCqn(BookshopDomainService.scopeExpandedOrdersByCurrentUser(context.getCqn(), username));
    }

    @Before(event = CqnService.EVENT_READ, entity = "bookshop.CustomerService.Orders")
    public void scopeOrdersToCurrentUser(CdsReadEventContext context) {
        String username = BookshopDomainService.currentSessionUsername();
        if (username == null) {
            return;
        }
        context.setCqn(BookshopDomainService.scopeOrdersByCurrentUser(context.getCqn(), username));
    }

    @Before(event = CqnService.EVENT_READ, entity = "bookshop.CustomerService.SupportRequests")
    public void scopeSupportRequestsToCurrentUser(CdsReadEventContext context) {
        String username = BookshopDomainService.currentSessionUsername();
        if (username == null) {
            return;
        }
        context.setCqn(BookshopDomainService.scopeOrdersByCurrentUser(context.getCqn(), username));
    }

    @Before(event = CqnService.EVENT_CREATE, entity = "bookshop.CustomerService.SupportRequests")
    @Transactional
    public void enrichSupportRequest(CdsCreateEventContext context) {
        var entries = context.getCqn().entries();
        if (entries.isEmpty()) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Support request payload is missing");
        }
        domain.prepareSupportRequest(context.getModel(), entries.get(0), credentialStore);
    }

    @Before(event = CqnService.EVENT_CREATE, entity = "bookshop.CustomerService.Orders")
    @Transactional
    public void validateAndReduceStock(CdsCreateEventContext context) {
        var entries = context.getCqn().entries();
        if (entries.isEmpty()) {
            throw new ServiceException(ErrorStatuses.BAD_REQUEST, "Order payload is missing");
        }
        Map<String, Object> data = entries.get(0);
        UUID bookId = BookshopDomainService.parseUuid(data.get("book_ID"), "Book ID");
        int quantity = BookshopDomainService.parsePositiveInt(data.get("quantity"), "Quantity");

        BookshopDomainService.OrderOwnerContext owner = BookshopDomainService.OrderOwnerContext
                .fromSession(credentialStore);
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

    @On(event = "orderBook", entity = "bookshop.CustomerService.Books")
    @Transactional
    public void orderBook(EventContext context) {
        UUID bookId = BookshopDomainService.extractBoundEntityId(context, null, "Book ID");
        int quantity = BookshopDomainService.parsePositiveInt(context.get("quantity"), "Quantity");

        BookshopDomainService.OrderOwnerContext owner = BookshopDomainService.OrderOwnerContext
                .fromSession(credentialStore);
        Map<String, Object> createdOrder = domain.createOrder(context.getModel(), bookId, quantity, owner);
        context.getMessages().success(
                String.format("Order confirmed for %d unit(s) (Total: %s %s).",
                        quantity, createdOrder.get("totalAmount"), createdOrder.get("currency")));
        context.put("result", createdOrder);
        context.setCompleted();
    }

    @On(event = "cancelOrder", entity = "bookshop.CustomerService.Orders")
    @Transactional
    public void cancelOrder(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, context.get("order_ID"), "Order ID");
        domain.cancelOrder(context.getModel(), orderId);
        context.getMessages().success("Order cancelled and stock restored.");
        context.setCompleted();
    }

    @On(event = "generateInvoice", entity = "bookshop.CustomerService.Orders")
    @Transactional
    public void generateInvoice(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, null, "Order ID");
        String username = BookshopDomainService.currentSessionUsername();
        Map<String, Object> invoiced = domain.generateInvoice(
                context.getModel(),
                orderId,
                username,
                username != null,
                null);
        context.put("result", invoiced);
        context.setCompleted();
    }

    @On(event = "rateOrder", entity = "bookshop.CustomerService.Orders")
    @Transactional
    public void rateOrder(EventContext context) {
        UUID orderId = BookshopDomainService.extractBoundEntityId(context, null, "Order ID");
        int rating = BookshopDomainService.parseRating(context.get("rating"));
        String username = BookshopDomainService.currentSessionUsername();
        Map<String, Object> rated = domain.rateOrder(
                context.getModel(), orderId, rating, username, "bookshop.CustomerService.Orders");
        context.getMessages().success(String.format("Rating saved (%d / 5). Book rating updated.", rating));
        context.put("result", rated);
        context.setCompleted();
    }
}
