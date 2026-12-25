package com.bookshop;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("development")
@TestPropertySource(properties = "bookshop.credentials.file=target/test-credentials.csv")
class BookshopApplicationTests {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession loginAs(String username, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{\"username\":\"%s\",\"password\":\"%s\"}", username, password)))
            .andExpect(status().isOk())
            .andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void testAuthSignupAndRoleBasedFlows() throws Exception {
        // Static entrypoints and UI manifests
        mockMvc.perform(get("/index.html"))
            .andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/bookshop-ui/webapp/index.html"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/manifest.json"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/Component.js"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/App.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/Login.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/Home.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/UserBooks.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/CustomerBooks.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/Invoices.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/CustomerTracking.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/CustomerSupport.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/view/UserSupport.view.xml"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/controller/Home.controller.js"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/controller/Invoices.controller.js"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/controller/CustomerTracking.controller.js"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/controller/CustomerSupport.controller.js"))
            .andExpect(status().isOk());
        mockMvc.perform(get("/bookshop-ui/webapp/controller/UserSupport.controller.js"))
            .andExpect(status().isOk());

        // Unauthenticated OData & Invoice endpoints are protected
        mockMvc.perform(get("/odata/v4/catalog/Books"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/odata/v4/customer/Books"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/invoices"))
            .andExpect(status().isUnauthorized());

        // Sign up a new customer in CSV and prevent duplicates
        mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"newreader\",\"password\":\"secret12\",\"fullName\":\"New Reader\",\"role\":\"CUSTOMER\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.role", is("CUSTOMER")));

        mockMvc.perform(post("/api/auth/signup")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"newreader\",\"password\":\"secret12\",\"fullName\":\"Dup Reader\",\"role\":\"CUSTOMER\"}"))
            .andExpect(status().isConflict());

        // Customer session can access CustomerService but is forbidden from User inventory service
        MockHttpSession customerSession = loginAs("newreader", "secret12");
        mockMvc.perform(get("/odata/v4/customer/Books").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value", hasSize(greaterThanOrEqualTo(10))));

        mockMvc.perform(get("/odata/v4/catalog/Books").session(customerSession))
            .andExpect(status().isForbidden());

        // Customer updates profile address and changes password in CSV
        mockMvc.perform(put("/api/auth/profile")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Reader Updated\",\"email\":\"reader@example.com\",\"phone\":\"9876543210\",\"address\":\"221B Baker St\",\"city\":\"London\",\"postalCode\":\"NW1\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fullName", is("Reader Updated")))
            .andExpect(jsonPath("$.address", is("221B Baker St")))
            .andExpect(jsonPath("$.city", is("London")));

        mockMvc.perform(post("/api/auth/password")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"wrongpass\",\"newPassword\":\"newpass99\"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/auth/password")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"secret12\",\"newPassword\":\"newpass99\"}"))
            .andExpect(status().isOk());

        customerSession = loginAs("newreader", "newpass99");
        mockMvc.perform(get("/api/auth/me").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.address", is("221B Baker St")));

        // Customer can order, generate user-scoped invoice + PDF, and cancel via CustomerService
        MvcResult custOrderResult = mockMvc.perform(post("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)/bookshop.CustomerService.orderBook")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\": 2}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status", is("CONFIRMED")))
            .andExpect(jsonPath("$.totalAmount", is(25.98)))
            .andExpect(jsonPath("$.createdBy", is("newreader")))
            .andExpect(jsonPath("$.trackingNumber", notNullValue()))
            .andExpect(jsonPath("$.trackingStatus", is("ORDER_PLACED")))
            .andReturn();

        var custOrderJson = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(custOrderResult.getResponse().getContentAsString());
        String custOrderId = custOrderJson.get("ID").asText();
        String custTrackingNumber = custOrderJson.get("trackingNumber").asText();
        assertTrue(custTrackingNumber.startsWith("TRK-"));

        mockMvc.perform(get("/api/invoices").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items", hasSize(1)))
            .andExpect(jsonPath("$.items[0].createdBy", is("newreader")))
            .andExpect(jsonPath("$.items[0].invoiceStatus", is("NOT_GENERATED")));

        // Expanded Book Orders show only orders placed by the logged-in user
        mockMvc.perform(get("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)?$expand=orders($orderby=orderDate desc)")
                .session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.orders", hasSize(1)))
            .andExpect(jsonPath("$.orders[0].createdBy", is("newreader")));

        MockHttpSession otherCustomerSession = loginAs("customer", "customer123");
        mockMvc.perform(get("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)?$expand=orders($orderby=orderDate desc)")
                .session(otherCustomerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.orders", hasSize(0)));

        mockMvc.perform(post("/api/invoices/" + custOrderId + "/generate")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"deliveryZone\":\"London Metro\",\"paymentTerms\":\"15 Days Credit\",\"customerReference\":\"REF-001\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.invoiceNumber", notNullValue()))
            .andExpect(jsonPath("$.deliveryNoteNo", notNullValue()))
            .andExpect(jsonPath("$.invoiceStatus", is("ISSUED")))
            .andExpect(jsonPath("$.paymentTerms", is("15 Days Credit")));

        MvcResult pdfResult = mockMvc.perform(get("/api/invoices/" + custOrderId + "/pdf").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(content().contentType(MediaType.APPLICATION_PDF))
            .andReturn();
        byte[] pdfBytes = pdfResult.getResponse().getContentAsByteArray();
        assertTrue(new String(pdfBytes, 0, Math.min(8, pdfBytes.length)).startsWith("%PDF-1.4"));

        // Verify initial baseline rating on The Great Gatsby (4.40, count 1)
        mockMvc.perform(get("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)")
                .session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating", is(4.4)))
            .andExpect(jsonPath("$.ratingCount", is(1)));

        // Customer rates their order: invalid rating rejected, valid 5 -> (4.40 + 5) / 2 = 4.70, update to 3 -> 3.70
        mockMvc.perform(post("/odata/v4/customer/Orders(" + custOrderId + ")/bookshop.CustomerService.rateOrder")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\": 6}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/odata/v4/customer/Orders(" + custOrderId + ")/bookshop.CustomerService.rateOrder")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\": 5}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customerRating", is(5)));

        mockMvc.perform(get("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)")
                .session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating", is(4.7)))
            .andExpect(jsonPath("$.ratingCount", is(2)));

        mockMvc.perform(post("/odata/v4/customer/Orders(" + custOrderId + ")/bookshop.CustomerService.rateOrder")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\": 3}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customerRating", is(3)));

        mockMvc.perform(get("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)")
                .session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating", is(3.7)))
            .andExpect(jsonPath("$.ratingCount", is(2)));

        // Different user cannot access newreader's invoice PDF, rate newreader's order, or see newreader's order in Books detail panel
        MockHttpSession userSession = loginAs("user", "user123");
        mockMvc.perform(get("/api/invoices/" + custOrderId + "/pdf").session(userSession))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/odata/v4/catalog/Orders(" + custOrderId + ")/bookshop.CatalogService.rateOrder")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\": 1}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/odata/v4/catalog/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)?$expand=orders($orderby=orderDate desc)")
                .session(userSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.orders", hasSize(0)));

        // Staff updates tracking status and note; customer sees updated tracking immediately
        mockMvc.perform(post("/odata/v4/catalog/Orders(" + custOrderId + ")/bookshop.CatalogService.updateTracking")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackingStatus\":\"BOGUS\",\"trackingNote\":\"bad\"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/odata/v4/catalog/Orders(" + custOrderId + ")/bookshop.CatalogService.updateTracking")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackingStatus\":\"SHIPPED\",\"trackingNote\":\"Dispatched from central warehouse\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trackingStatus", is("SHIPPED")))
            .andExpect(jsonPath("$.trackingNote", is("Dispatched from central warehouse")));

        mockMvc.perform(get("/odata/v4/customer/Orders(" + custOrderId + ")")
                .session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trackingNumber", is(custTrackingNumber)))
            .andExpect(jsonPath("$.trackingStatus", is("SHIPPED")))
            .andExpect(jsonPath("$.trackingNote", is("Dispatched from central warehouse")));

        // Customer connects to support team with issue/requirement (spoofed status/name overwritten by server)
        mockMvc.perform(post("/odata/v4/customer/SupportRequests")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"order_ID\":\"" + custOrderId + "\",\"issueType\":\"Order Tracking\",\"subject\":\"ETA\",\"message\":\"\"}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/odata/v4/customer/SupportRequests")
                .session(otherCustomerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"order_ID\":\"" + custOrderId + "\",\"issueType\":\"Order Tracking\",\"subject\":\"ETA\",\"message\":\"Trying foreign order\"}"))
            .andExpect(status().isForbidden());

        MvcResult supportResult = mockMvc.perform(post("/odata/v4/customer/SupportRequests")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"order_ID\":\"" + custOrderId + "\",\"issueType\":\"Delivery Delay\",\"subject\":\"Need delivery update\",\"message\":\"Please confirm arrival date\",\"status\":\"RESOLVED\",\"customerName\":\"Spoof\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status", is("OPEN")))
            .andExpect(jsonPath("$.customerName", is("Reader Updated")))
            .andExpect(jsonPath("$.customerEmail", is("reader@example.com")))
            .andExpect(jsonPath("$.customerPhone", is("9876543210")))
            .andExpect(jsonPath("$.productTitle", is("The Great Gatsby")))
            .andExpect(jsonPath("$.trackingNumber", is(custTrackingNumber)))
            .andReturn();

        String supportId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(supportResult.getResponse().getContentAsString()).get("ID").asText();

        // Other customer cannot see newreader's support request
        mockMvc.perform(get("/odata/v4/customer/SupportRequests").session(otherCustomerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value", hasSize(0)));

        // Staff sees full request with customer & product details in CatalogService and responds
        mockMvc.perform(get("/odata/v4/catalog/SupportRequests").session(userSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value", hasSize(1)))
            .andExpect(jsonPath("$.value[0].customerEmail", is("reader@example.com")))
            .andExpect(jsonPath("$.value[0].customerAddr", is("221B Baker St, London, NW1")))
            .andExpect(jsonPath("$.value[0].productTitle", is("The Great Gatsby")))
            .andExpect(jsonPath("$.value[0].message", is("Please confirm arrival date")));

        mockMvc.perform(post("/odata/v4/catalog/SupportRequests(" + supportId + ")/bookshop.CatalogService.respondSupportRequest")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"RESOLVED\",\"staffResponse\":\"Arriving tomorrow afternoon.\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status", is("RESOLVED")))
            .andExpect(jsonPath("$.staffResponse", is("Arriving tomorrow afternoon.")));

        mockMvc.perform(get("/odata/v4/customer/SupportRequests").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value", hasSize(1)))
            .andExpect(jsonPath("$.value[0].status", is("RESOLVED")))
            .andExpect(jsonPath("$.value[0].staffResponse", is("Arriving tomorrow afternoon.")));

        mockMvc.perform(post("/odata/v4/customer/Orders(" + custOrderId + ")/bookshop.CustomerService.cancelOrder")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isNoContent());

        // Cancelled order sets trackingStatus to CANCELLED and blocks tracking updates
        mockMvc.perform(get("/odata/v4/customer/Orders(" + custOrderId + ")").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.trackingStatus", is("CANCELLED")));

        mockMvc.perform(post("/odata/v4/catalog/Orders(" + custOrderId + ")/bookshop.CatalogService.updateTracking")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"trackingStatus\":\"DELIVERED\",\"trackingNote\":\"Should fail\"}"))
            .andExpect(status().isBadRequest());

        // Cancelling a rated order excludes it from the book's average and blocks further rating
        mockMvc.perform(get("/odata/v4/customer/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)")
                .session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rating", is(4.4)))
            .andExpect(jsonPath("$.ratingCount", is(1)));

        mockMvc.perform(post("/odata/v4/customer/Orders(" + custOrderId + ")/bookshop.CustomerService.rateOrder")
                .session(customerSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\": 4}"))
            .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/invoices").session(customerSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].status", is("CANCELLED")))
            .andExpect(jsonPath("$.items[0].invoiceStatus", is("VOIDED")));

        // User session can increase stock, edit stock count, and manage orders
        mockMvc.perform(post("/odata/v4/catalog/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)/bookshop.CatalogService.increaseStock")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\": 5}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stock", is(30)));

        mockMvc.perform(patch("/odata/v4/catalog/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"stock\": 25}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stock", is(25)));

        // Direct order creation + insufficient stock rejection
        mockMvc.perform(post("/odata/v4/catalog/Orders")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"book_ID\": \"0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a\", \"quantity\": 999}"))
            .andExpect(status().isBadRequest());

        MvcResult staffOrderResult = mockMvc.perform(post("/odata/v4/catalog/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)/bookshop.CatalogService.orderBook")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\": 3}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status", is("CONFIRMED")))
            .andExpect(jsonPath("$.totalAmount", is(38.97)))
            .andReturn();

        String staffOrderId = com.fasterxml.jackson.databind.json.JsonMapper.builder().build()
            .readTree(staffOrderResult.getResponse().getContentAsString()).get("ID").asText();

        // Staff rates their own order: (4.40 + 2) / 2 = 3.20
        mockMvc.perform(post("/odata/v4/catalog/Orders(" + staffOrderId + ")/bookshop.CatalogService.rateOrder")
                .session(userSession)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\": 2}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.customerRating", is(2)));

        mockMvc.perform(get("/odata/v4/catalog/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)")
                .session(userSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stock", is(22)))
            .andExpect(jsonPath("$.criticality", is(3)))
            .andExpect(jsonPath("$.stockStatus", is("In Stock")))
            .andExpect(jsonPath("$.rating", is(3.2)))
            .andExpect(jsonPath("$.ratingCount", is(2)));

        // Staff sees only their own order in Books($expand=orders), while CatalogService.Orders keeps storewide view
        mockMvc.perform(get("/odata/v4/catalog/Books(0193f7d8-7c2a-4f8b-9d1e-3a5b7c9e2f4a)?$expand=orders($orderby=orderDate desc)")
                .session(userSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.orders", hasSize(1)))
            .andExpect(jsonPath("$.orders[0].createdBy", is("user")));

        mockMvc.perform(get("/odata/v4/catalog/Orders").session(userSession))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value", hasSize(2)));
    }
}
