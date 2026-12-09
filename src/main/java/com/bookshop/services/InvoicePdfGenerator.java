package com.bookshop.services;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Generates a structured A4 PDF (PDF 1.4) invoice matching the Bookshop enterprise invoice layout.
 * Implemented using pure JDK vector/text streams with zero external PDF dependencies.
 */
public final class InvoicePdfGenerator {

    private static final DateTimeFormatter DD_MM_YYYY =
        DateTimeFormatter.ofPattern("dd.MM.yyyy").withZone(ZoneOffset.UTC);

    private static final String[] ONES = {
        "", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine",
        "Ten", "Eleven", "Twelve", "Thirteen", "Fourteen", "Fifteen", "Sixteen",
        "Seventeen", "Eighteen", "Nineteen"
    };
    private static final String[] TENS = {
        "", "", "Twenty", "Thirty", "Forty", "Fifty", "Sixty", "Seventy", "Eighty", "Ninety"
    };

    private InvoicePdfGenerator() {
    }

    public static byte[] generateInvoicePdf(Map<String, Object> data) {
        StringBuilder cs = new StringBuilder(8192);

        String storeName = "BOOKSHOP MANAGEMENT STORE";
        String storeAddr1 = "Enterprise Catalog & Fulfillment Center";
        String storeAddr2 = "Support: support@bookshop.local · Tel: +1 (800) 555-0199";
        String storeReg = "Store Reg: BK-SAP-CAP-2026";

        String customerInfo = firstNonBlank(str(data.get("customerName")), str(data.get("createdBy")), "Customer");
        String username = firstNonBlank(str(data.get("createdBy")), "customer");
        String customerFirstName = customerInfo.split("\\s+")[0];
        String customerAddress = firstNonBlank(str(data.get("customerAddress")), str(data.get("deliveryAddress")), "On file / Standard");
        String deliveryAddress = firstNonBlank(str(data.get("deliveryAddress")), customerAddress);
        String zone = firstNonBlank(str(data.get("deliveryZone")), "Standard Delivery");
        String phone = str(data.get("phone"));
        String email = str(data.get("email"));
        String contactInfo = buildContact(customerFirstName, phone, email);
        String currency = firstNonBlank(str(data.get("currency")), "EUR");
        String paymentTerms = firstNonBlank(str(data.get("paymentTerms")), "Immediate Payment") + " & " + currency;

        String invoiceNo = firstNonBlank(str(data.get("invoiceNumber")), "90000001");
        String deliveryNoteNo = firstNonBlank(str(data.get("deliveryNoteNo")), "80000001");
        String invoiceDate = formatDate(data.get("invoicedAt"), data.get("orderDate"));
        String orderId = str(data.get("ID"));
        String shortOrderId = orderId.length() > 18 ? orderId.substring(0, 18) + "..." : orderId;
        String salesRepFirst = firstNonBlank(str(data.get("salesRep")), "Store Team");
        String custRef = firstNonBlank(str(data.get("customerReference")), username);
        String orderStatus = firstNonBlank(str(data.get("status")), "CONFIRMED");
        String invoiceStatus = firstNonBlank(str(data.get("invoiceStatus")), "ISSUED");

        String bookId = str(data.get("book_ID"));
        String itemCode = bookId.length() >= 8 ? bookId.substring(bookId.length() - 8).toUpperCase(Locale.ROOT) : firstNonBlank(bookId, "BK-001");
        String bookTitle = firstNonBlank(str(data.get("bookTitle")), "Book Item");
        String bookAuthor = str(data.get("bookAuthor"));
        String itemNameLine1 = bookTitle;
        String itemNameLine2 = bookAuthor.isBlank() ? "" : "by " + bookAuthor;
        String qtyStr = firstNonBlank(str(data.get("quantity")), "1");
        BigDecimal totalAmt = decimalField(data.get("totalAmount"));
        BigDecimal unitPrice = decimalField(data.get("unitPrice"));
        if (unitPrice.compareTo(BigDecimal.ZERO) == 0 && !qtyStr.equals("0")) {
            try {
                int q = Integer.parseInt(qtyStr);
                if (q > 0) {
                    unitPrice = totalAmt.divide(BigDecimal.valueOf(q), 2, RoundingMode.HALF_UP);
                }
            } catch (NumberFormatException ignored) {
                // fallback stays 0.00
            }
        }

        // A4 Portrait: 595 x 842 pt. Margins L=32, R=32 -> usable width 531 (x: 32..563)
        // 1. Top Seller Header Block (y: 760..810)
        text(cs, 32, 800, 10.5f, true, storeName);
        text(cs, 32, 787, 8.0f, false, storeAddr1);
        text(cs, 32, 776, 8.0f, false, storeAddr2);
        text(cs, 32, 765, 8.0f, false, storeReg);

        // Center Geometric Logo Mark & Brand
        cs.append("0.04 0.31 0.61 rg\n");
        cs.append("258 792 m 270 806 l 282 792 l 270 778 l f\n");
        cs.append("1 1 1 rg 265 792 m 270 798 l 275 792 l 270 786 l f\n");
        cs.append("0 0 0 rg\n");
        text(cs, 290, 793, 12.0f, true, "BOOKSHOP");
        text(cs, 290, 781, 8.0f, true, "MANAGEMENT");

        // Top Right Tax/Invoice Status summary
        text(cs, 435, 800, 8.5f, true, "Tax & Digital Invoice");
        text(cs, 435, 788, 8.0f, false, "Order Status: " + orderStatus);
        text(cs, 435, 777, 8.0f, false, "Invoice Status: " + invoiceStatus);

        // 2. Full-Width "INVOICE" Banner Box (y: 724..748)
        rect(cs, 32, 724, 531, 24, 0.9f);
        text(cs, 272, 732, 12.5f, true, "INVOICE");

        // 3. 2-Column Metadata Border Box (y: 604..716, height 112)
        rect(cs, 32, 604, 531, 112, 0.8f);
        line(cs, 298, 604, 298, 716, 0.6f);

        // Left metadata rows
        float ly = 702;
        metaRow(cs, 38, 128, ly, "Customer Information", ": " + truncate(customerInfo + " (" + username + ")", 32));
        metaRow(cs, 38, 128, ly - 16, "Customer Address", ": " + truncate(customerAddress, 34));
        metaRow(cs, 38, 128, ly - 32, "Delivery Address", ": " + truncate(deliveryAddress, 34));
        metaRow(cs, 38, 128, ly - 48, "Zone", ": " + truncate(zone, 32));
        metaRow(cs, 38, 128, ly - 64, "Contact Person Info", ": " + truncate(contactInfo, 34));
        metaRow(cs, 38, 128, ly - 80, "Payment Terms", ": " + truncate(paymentTerms, 34));

        // Right metadata rows
        metaRow(cs, 304, 404, ly, "Invoice No. & Date", ": " + invoiceNo + " & " + invoiceDate);
        text(cs, 304, ly - 17, 8.0f, true, "Invoice Bar Code");
        text(cs, 404, ly - 17, 8.0f, false, ":");
        drawBarcode(cs, 412, ly - 21, invoiceNo);
        metaRow(cs, 304, 404, ly - 36, "Delivery Note & Date", ": " + deliveryNoteNo + " & " + invoiceDate);
        metaRow(cs, 304, 404, ly - 52, "Sales Order No.", ": " + truncate(shortOrderId, 26));
        metaRow(cs, 304, 404, ly - 68, "Sales Responsible", ": " + truncate(salesRepFirst, 26));
        metaRow(cs, 304, 404, ly - 84, "Customer Reference", ": " + truncate(custRef, 26));

        // 4. Itemized Table (y: 444..592)
        // Columns: x=32 | S.No(36) | Code(78) | ItemName(195) | Unit(36) | Qty(38) | Price(70) | Net(78) = 531 (ends at 563)
        float tTop = 592;
        float tHeadBottom = 556;
        float tRowBottom = 516;
        float tTot1Bottom = 494;
        float tTot2Bottom = 472;

        // Header background tint + outer border
        cs.append("0.94 0.96 0.99 rg 32 556 531 36 re f 0 0 0 rg\n");
        rect(cs, 32, tTot2Bottom, 531, tTop - tTot2Bottom, 0.9f);
        line(cs, 32, tHeadBottom, 563, tHeadBottom, 0.8f);
        line(cs, 32, tRowBottom, 563, tRowBottom, 0.8f);
        line(cs, 32, tTot1Bottom, 563, tTot1Bottom, 0.7f);

        // Vertical column dividers across header & item row
        float[] colX = {68, 146, 341, 377, 415, 485};
        for (int i = 0; i < colX.length; i++) {
            float bottomY = (i == 5) ? tTot2Bottom : tRowBottom;
            line(cs, colX[i], bottomY, colX[i], tTop, 0.6f);
        }

        // Column headers
        text(cs, 38, 572, 8.2f, true, "S. No");
        text(cs, 74, 577, 8.2f, true, "Book ID /");
        text(cs, 74, 566, 8.2f, true, "Item Code");
        text(cs, 215, 572, 8.2f, true, "Item Name");
        text(cs, 349, 572, 8.2f, true, "Unit");
        text(cs, 388, 572, 8.2f, true, "Qty");
        text(cs, 430, 577, 8.2f, true, "Price");
        text(cs, 428, 566, 7.8f, false, "(" + currency + ")");
        text(cs, 496, 577, 8.2f, true, "Net Amount");
        text(cs, 506, 566, 7.8f, false, "(" + currency + ")");

        // Item Row 1
        text(cs, 46, 534, 8.5f, false, "1");
        text(cs, 74, 534, 8.2f, false, itemCode);
        text(cs, 152, 539, 8.5f, true, truncate(itemNameLine1, 34));
        if (!itemNameLine2.isBlank()) {
            text(cs, 152, 526, 7.8f, false, truncate(itemNameLine2, 36));
        }
        text(cs, 352, 534, 8.5f, false, "PC");
        text(cs, 392, 534, 8.5f, false, qtyStr);
        text(cs, 434, 534, 8.5f, false, formatMoney(unitPrice));
        text(cs, 506, 534, 8.5f, false, formatMoney(totalAmt));

        // Total Summary Rows
        text(cs, 330, 501, 8.5f, true, "TOTAL AMOUNT (" + currency + ")");
        text(cs, 506, 501, 8.8f, true, formatMoney(totalAmt));

        text(cs, 346, 479, 8.5f, true, "Total Value (" + currency + ")");
        text(cs, 506, 479, 8.8f, true, formatMoney(totalAmt));

        // 5. Amount in Words & Prepared By
        String words = amountToWords(totalAmt, currency);
        text(cs, 32, 446, 8.5f, true, "Amount in Words :");
        text(cs, 128, 446, 8.5f, false, truncate(words, 78));

        text(cs, 32, 424, 8.5f, true, "Prepared by :");
        text(cs, 102, 424, 8.5f, false, truncate("Bookshop System (" + customerInfo + ")", 60));

        // 6. Divider + Claims & Return Policy Note (matching reference layout)
        line(cs, 32, 404, 563, 404, 0.7f);
        text(cs, 32, 386, 8.0f, false, "Kindly note that any claims, discrepancies, or return requests should be submitted within 7 days from the invoice date.");
        text(cs, 32, 374, 8.0f, false, "Returned items must be in their original condition. We appreciate your understanding and cooperation.");

        if ("VOIDED".equalsIgnoreCase(invoiceStatus) || "CANCELLED".equalsIgnoreCase(orderStatus)) {
            cs.append("0.75 0.12 0.18 rg\n");
            text(cs, 32, 352, 9.5f, true, "NOTE: THIS ORDER WAS CANCELLED AND THE INVOICE IS VOIDED.");
            cs.append("0 0 0 rg\n");
        }

        // Bottom Centered Store Contact Footer
        line(cs, 32, 62, 563, 62, 0.5f);
        text(cs, 182, 46, 8.0f, false, "support@bookshop.local  |  Bookshop Management  |  Invoice " + invoiceNo);

        return assemblePdfDocument(cs.toString());
    }

    private static byte[] assemblePdfDocument(String contentStream) {
        byte[] streamBytes = contentStream.getBytes(StandardCharsets.ISO_8859_1);
        List<String> objects = new ArrayList<>();
        objects.add("1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");
        objects.add("2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n");
        objects.add(
            "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] " +
            "/Resources << /Font << /F1 4 0 R /F2 5 0 R >> >> /Contents 6 0 R >>\nendobj\n"
        );
        objects.add("4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>\nendobj\n");
        objects.add("5 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>\nendobj\n");
        objects.add(
            "6 0 obj\n<< /Length " + streamBytes.length + " >>\nstream\n" +
            contentStream + "\nendstream\nendobj\n"
        );

        ByteArrayOutputStream out = new ByteArrayOutputStream(streamBytes.length + 1024);
        writeAscii(out, "%PDF-1.4\n");
        List<Integer> offsets = new ArrayList<>();
        offsets.add(0); // object 0
        for (String obj : objects) {
            offsets.add(out.size());
            writeAscii(out, obj);
        }
        int xrefOffset = out.size();
        writeAscii(out, "xref\n0 " + (objects.size() + 1) + "\n");
        writeAscii(out, "0000000000 65535 f \n");
        for (int i = 1; i < offsets.size(); i++) {
            writeAscii(out, String.format(Locale.ROOT, "%010d 00000 n \n", offsets.get(i)));
        }
        writeAscii(out, "trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R >>\n");
        writeAscii(out, "startxref\n" + xrefOffset + "\n%%EOF\n");
        return out.toByteArray();
    }

    private static void writeAscii(ByteArrayOutputStream out, String text) {
        out.writeBytes(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static void metaRow(StringBuilder cs, float xLabel, float xValue, float y, String label, String value) {
        text(cs, xLabel, y, 8.0f, true, label);
        text(cs, xValue, y, 8.0f, false, value);
    }

    private static void text(StringBuilder cs, float x, float y, float size, boolean bold, String value) {
        cs.append("BT /")
            .append(bold ? "F2" : "F1")
            .append(' ')
            .append(String.format(Locale.ROOT, "%.1f", size))
            .append(" Tf ")
            .append(String.format(Locale.ROOT, "%.1f %.1f", x, y))
            .append(" Td (")
            .append(escapePdfString(value))
            .append(") Tj ET\n");
    }

    private static void rect(StringBuilder cs, float x, float y, float w, float h, float lineWidth) {
        cs.append(String.format(Locale.ROOT, "%.2f w %.1f %.1f %.1f %.1f re S\n", lineWidth, x, y, w, h));
    }

    private static void line(StringBuilder cs, float x1, float y1, float x2, float y2, float lineWidth) {
        cs.append(String.format(Locale.ROOT, "%.2f w %.1f %.1f m %.1f %.1f l S\n", lineWidth, x1, y1, x2, y2));
    }

    private static void drawBarcode(StringBuilder cs, float startX, float y, String code) {
        float x = startX;
        String seed = code == null ? "90000001" : code;
        for (int i = 0; i < seed.length(); i++) {
            int ch = seed.charAt(i);
            for (int bit = 0; bit < 4; bit++) {
                float w = ((ch >> bit) & 1) == 1 ? 1.8f : 0.9f;
                cs.append(String.format(Locale.ROOT, "%.1f %.1f %.1f 14.0 re f\n", x, y, w));
                x += w + (((ch + bit) % 2 == 0) ? 1.4f : 0.9f);
            }
        }
    }

    private static String escapePdfString(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' || c == '(' || c == ')') {
                sb.append('\\').append(c);
            } else if (c >= 32 && c <= 126) {
                sb.append(c);
            } else if (c == '\u2014' || c == '\u2013') {
                sb.append('-');
            } else if (c == '\u00B7') {
                sb.append('|');
            } else {
                sb.append(' ');
            }
        }
        return sb.toString();
    }

    private static String buildContact(String firstName, String phone, String email) {
        List<String> parts = new ArrayList<>();
        if (!firstName.isBlank()) { parts.add(firstName); }
        if (!phone.isBlank()) { parts.add(phone); }
        if (parts.isEmpty() && !email.isBlank()) { parts.add(email); }
        return parts.isEmpty() ? "On file" : String.join(" | ", parts);
    }

    private static String formatDate(Object primary, Object fallback) {
        Object target = primary != null ? primary : fallback;
        if (target == null) {
            return DD_MM_YYYY.format(Instant.now());
        }
        if (target instanceof Instant inst) {
            return DD_MM_YYYY.format(inst);
        }
        try {
            return DD_MM_YYYY.format(Instant.parse(target.toString()));
        } catch (Exception e) {
            String raw = target.toString();
            return raw.length() >= 10 ? raw.substring(0, 10) : raw;
        }
    }

    private static String formatMoney(BigDecimal val) {
        return val.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static BigDecimal decimalField(Object val) {
        if (val instanceof BigDecimal bd) {
            return bd;
        }
        if (val instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        return BigDecimal.ZERO;
    }

    private static String amountToWords(BigDecimal amount, String currency) {
        BigDecimal scaled = amount.setScale(2, RoundingMode.HALF_UP);
        long whole = scaled.longValue();
        int cents = scaled.remainder(BigDecimal.ONE).movePointRight(2).intValue();
        String currencyWord = switch (currency.toUpperCase(Locale.ROOT)) {
            case "USD" -> "US Dollars";
            case "INR" -> "Indian Rupees";
            case "QAR" -> "Qatari Riyals";
            default -> "Euros";
        };
        String subunitWord = "INR".equalsIgnoreCase(currency) ? "Paise" : "Cents";
        String wholeWords = numberToWords(whole);
        if (cents > 0) {
            return wholeWords + " " + currencyWord + " and " + numberToWords(cents) + " " + subunitWord + " Only";
        }
        return wholeWords + " " + currencyWord + " Only";
    }

    private static String numberToWords(long n) {
        if (n == 0) {
            return "Zero";
        }
        if (n < 20) {
            return ONES[(int) n];
        }
        if (n < 100) {
            return TENS[(int) (n / 10)] + (n % 10 != 0 ? " " + ONES[(int) (n % 10)] : "");
        }
        if (n < 1000) {
            return ONES[(int) (n / 100)] + " Hundred" + (n % 100 != 0 ? " " + numberToWords(n % 100) : "");
        }
        if (n < 1_000_000) {
            return numberToWords(n / 1000) + " Thousand" + (n % 1000 != 0 ? " " + numberToWords(n % 1000) : "");
        }
        return String.valueOf(n);
    }

    private static String str(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return "";
    }

    private static String truncate(String s, int max) {
        if (s == null || s.length() <= max) {
            return s == null ? "" : s;
        }
        return s.substring(0, Math.max(0, max - 3)) + "...";
    }
}
