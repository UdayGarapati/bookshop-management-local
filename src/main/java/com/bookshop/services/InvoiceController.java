package com.bookshop.services;

import com.bookshop.auth.AuthController;
import com.bookshop.auth.CredentialStoreService;
import com.sap.cds.services.ErrorStatuses;
import com.sap.cds.services.ServiceException;
import com.sap.cds.services.request.RequestContext;
import com.sap.cds.services.runtime.CdsRuntime;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * User-scoped Invoice API serving the logged-in user's orders, persisted invoice fields, and generated PDF documents.
 */
@RestController
@RequestMapping("/api/invoices")
public class InvoiceController {

    private final BookshopDomainService domain;
    private final CredentialStoreService credentialStore;
    private final CdsRuntime cdsRuntime;

    public InvoiceController(
        BookshopDomainService domain,
        CredentialStoreService credentialStore,
        CdsRuntime cdsRuntime
    ) {
        this.domain = domain;
        this.credentialStore = credentialStore;
        this.cdsRuntime = cdsRuntime;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> listMyInvoices(HttpServletRequest request) {
        String username = sessionUsername(request);
        if (username == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Authentication required."));
        }
        List<Map<String, Object>> items = cdsRuntime.requestContext().run(
            (Function<RequestContext, List<Map<String, Object>>>) ctx ->
                domain.getUserOrdersForInvoices(ctx.getModel(), username)
        );
        return ResponseEntity.ok(Map.of("items", items, "username", username));
    }

    @PostMapping("/{orderId}/generate")
    @Transactional
    public ResponseEntity<Map<String, Object>> generateInvoice(
        @PathVariable("orderId") String orderIdRaw,
        @RequestBody(required = false) Map<String, String> payload,
        HttpServletRequest request
    ) {
        String username = sessionUsername(request);
        if (username == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Authentication required."));
        }
        try {
            UUID orderId = BookshopDomainService.parseUuid(orderIdRaw, "Order ID");
            Map<String, Object> invoiced = cdsRuntime.requestContext().run(
                (Function<RequestContext, Map<String, Object>>) ctx ->
                    domain.generateInvoice(ctx.getModel(), orderId, username, true, payload)
            );
            return ResponseEntity.ok(invoiced);
        } catch (ServiceException e) {
            return ResponseEntity.status(toHttpStatus(e)).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/{orderId}/pdf")
    @Transactional
    public ResponseEntity<?> downloadInvoicePdf(
        @PathVariable("orderId") String orderIdRaw,
        @RequestParam(value = "download", defaultValue = "false") boolean download,
        HttpServletRequest request
    ) {
        String username = sessionUsername(request);
        if (username == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Authentication required."));
        }
        try {
            UUID orderId = BookshopDomainService.parseUuid(orderIdRaw, "Order ID");
            Map<String, Object> invoiceData = cdsRuntime.requestContext().run(
                (Function<RequestContext, Map<String, Object>>) ctx ->
                    domain.prepareInvoicePdfPayload(ctx.getModel(), orderId, username, credentialStore)
            );
            byte[] pdfBytes = InvoicePdfGenerator.generateInvoicePdf(invoiceData);
            String invoiceNo = String.valueOf(invoiceData.getOrDefault("invoiceNumber", "Invoice"));

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_PDF);
            headers.setContentDisposition(
                (download ? ContentDisposition.attachment() : ContentDisposition.inline())
                    .filename("Invoice_" + invoiceNo + ".pdf")
                    .build()
            );
            headers.setCacheControl("no-store, no-cache, must-revalidate");
            return new ResponseEntity<>(pdfBytes, headers, HttpStatus.OK);
        } catch (ServiceException e) {
            return ResponseEntity.status(toHttpStatus(e)).body(Map.of("error", e.getMessage()));
        }
    }

    private static String sessionUsername(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute(AuthController.SESSION_USER) == null) {
            return null;
        }
        return session.getAttribute(AuthController.SESSION_USER).toString();
    }

    private static HttpStatus toHttpStatus(ServiceException e) {
        if (e.getErrorStatus() == ErrorStatuses.NOT_FOUND) {
            return HttpStatus.NOT_FOUND;
        }
        if (e.getErrorStatus() == ErrorStatuses.FORBIDDEN) {
            return HttpStatus.FORBIDDEN;
        }
        return HttpStatus.BAD_REQUEST;
    }
}
