package com.sellerdesk.invoice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sellerdesk.common.security.Permission;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.inventory.InventoryTestApi;
import com.sellerdesk.invoice.service.PdfTestSupport;
import com.sellerdesk.order.OrderTestApi;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * Invoice and packing slip endpoints end to end (docs/modules/INVOICE.md §10.2): headers, PDF
 * content from the order snapshot, bulk rules, permissions and errors as JSON.
 */
class InvoiceIntegrationTest extends MongoIntegrationTestBase {

    private OrderTestApi orders;
    private TestOwner owner;
    private String variantId;
    private String productId;
    private String orderId;
    private String orderNumber;

    @BeforeEach
    void setUp() throws Exception {
        orders = new OrderTestApi(mockMvc);
        owner = createVerifiedOwner("invoice");
        String product = new ProductTestApi(mockMvc).createOk(owner.bearer(), "কটন পাঞ্জাবি", "PNJ-L");
        productId = ProductTestApi.id(product);
        variantId = ProductTestApi.variantId(product, 0);
        new InventoryTestApi(mockMvc).restockOk(owner.bearer(), variantId, 50);
        // 2 × ৳10 = ৳20, discount ৳5, delivery ৳60 (inside Dhaka) → total ৳75, advance ৳10 → COD ৳65.
        orderId = createOrder("রহিম উদ্দিন", 2, ",\"discount\":500,\"advancePaid\":1000");
        orderNumber = mongoTemplate.findById(new ObjectId(orderId), Document.class, "orders").getString("orderNumberPrefix")
                + "-" + mongoTemplate.findById(new ObjectId(orderId), Document.class, "orders").getLong("orderNumber");
    }

    private String createOrder(String customerName, int quantity, String extra) throws Exception {
        String json = """
                {"requestId":"%s",
                 "customer":{"name":"%s","phone":"01812345678",
                   "address":{"line":"বাড়ি ১২, রোড ৫","area":"মিরপুর","district":"ঢাকা","zone":"INSIDE_DHAKA"}},
                 "items":[%s],"source":"FACEBOOK"%s}"""
                .formatted(UUID.randomUUID(), customerName, OrderTestApi.line(variantId, quantity), extra);
        return OrderTestApi.id(orders.createOk(owner.bearer(), json));
    }

    private MvcResult getPdf(String path) throws Exception {
        return mockMvc.perform(get(path).header("Authorization", owner.bearer())
                        .accept(MediaType.APPLICATION_PDF, MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
    }

    @Test
    void theInvoiceIsAPdfWithTheOrderNumberAndTotalsAndOpensInline() throws Exception {
        MvcResult result = getPdf("/api/v1/orders/" + orderId + "/invoice");
        byte[] pdf = result.getResponse().getContentAsByteArray();

        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .isEqualTo("inline; filename=\"invoice-" + orderNumber + ".pdf\"");
        assertThat(result.getResponse().getContentLength()).isEqualTo(pdf.length);
        String text = PdfTestSupport.text(pdf);
        assertThat(text).contains("INVOICE", orderNumber, owner.shopName());
        assertThat(text).contains("৳20", "−৳5", "৳60", "৳75", "−৳10", "৳65");
        assertThat(text).contains("রহিম উদ্দিন", "কটন পাঞ্জাবি", "ঢাকা");
        assertThat(PdfTestSupport.fontNames(pdf)).anyMatch(n -> n.endsWith("+NotoSansBengali-Regular"));

        String download = mockMvc.perform(get("/api/v1/orders/" + orderId + "/invoice?download=true")
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk()).andReturn().getResponse().getHeader("Content-Disposition");
        assertThat(download).isEqualTo("attachment; filename=\"invoice-" + orderNumber + ".pdf\"");
    }

    @Test
    void thePackingSlipHasNoPrices() throws Exception {
        MvcResult result = getPdf("/api/v1/orders/" + orderId + "/packing-slip");
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .isEqualTo("inline; filename=\"packing-slip-" + orderNumber + ".pdf\"");
        String text = PdfTestSupport.text(result.getResponse().getContentAsByteArray());
        assertThat(text).contains("PACKING SLIP", orderNumber, "PNJ-L", "Total units 2", "রহিম উদ্দিন");
        assertThat(text).doesNotContain("৳");
    }

    @Test
    void thePdfShowsTheSnapshotNotTheCurrentProductOrCustomer() throws Exception {
        // Rename the product and change the customer after the order was placed.
        mongoTemplate.updateFirst(new Query(Criteria.where("_id").is(new ObjectId(productId))),
                new Update().set("name", "Renamed Product"), "products");
        mongoTemplate.updateMulti(new Query(Criteria.where("shopId").is(new ObjectId(owner.shopId()))),
                new Update().set("name", "Someone Else"), "customers");

        String text = PdfTestSupport.text(getPdf("/api/v1/orders/" + orderId + "/invoice").getResponse()
                .getContentAsByteArray());
        assertThat(text).contains("কটন পাঞ্জাবি", "রহিম উদ্দিন").doesNotContain("Renamed Product", "Someone Else");
    }

    @Test
    void aLogoThatCannotBeFetchedDoesNotStopThePdf() throws Exception {
        // Not our Cloudinary account: never fetched, and the PDF is printed without a logo.
        mongoTemplate.updateFirst(new Query(Criteria.where("_id").is(new ObjectId(owner.shopId()))),
                new Update().set("logo", new Document("url", "https://example.com/logo.png").append("publicId", "x")
                        .append("width", 100).append("height", 40).append("bytes", 2000L).append("format", "png")),
                "shops");
        assertThat(PdfTestSupport.text(getPdf("/api/v1/orders/" + orderId + "/invoice").getResponse()
                .getContentAsByteArray())).contains(orderNumber);
    }

    @Test
    void bulkPrintsOneDocumentPerOrderInTheRequestedOrder() throws Exception {
        String second = createOrder("Karim", 1, "");
        String third = createOrder("Jamal", 3, "");
        MvcResult result = mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"PACKING_SLIP\",\"orderIds\":[\"%s\",\"%s\",\"%s\"]}".formatted(third, orderId, second)))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        assertThat(result.getResponse().getHeader("Content-Disposition"))
                .matches("attachment; filename=\"packing-slips-\\d{4}-\\d{2}-\\d{2}-\\d{4}\\.pdf\"");
        byte[] pdf = result.getResponse().getContentAsByteArray();
        try (var doc = PdfTestSupport.open(pdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(3);
        }
        assertThat(PdfTestSupport.pageText(pdf, 1)).contains("Jamal").doesNotContain("Karim");
        assertThat(PdfTestSupport.pageText(pdf, 2)).contains("রহিম উদ্দিন", orderNumber);
        assertThat(PdfTestSupport.pageText(pdf, 3)).contains("Karim");
    }

    @Test
    void bulkLimitsAndValidation() throws Exception {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 51; i++) {
            many.add("\"" + new ObjectId() + "\"");
        }
        for (String body : List.of(
                "{\"type\":\"INVOICE\",\"orderIds\":[]}",
                "{\"type\":\"INVOICE\",\"orderIds\":[" + String.join(",", many) + "]}",
                "{\"type\":\"INVOICE\",\"orderIds\":[\"%s\",\"%s\"]}".formatted(orderId, orderId),
                "{\"orderIds\":[\"%s\"]}".formatted(orderId))) {
            mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", owner.bearer())
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"type\":\"RECEIPT\",\"orderIds\":[\"%s\"]}".formatted(orderId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void bulkWithAnUnknownIdIs404NamingItAndNoPdf() throws Exception {
        String unknown = new ObjectId().toHexString();
        mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", owner.bearer())
                        .accept(MediaType.APPLICATION_PDF)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"type\":\"INVOICE\",\"orderIds\":[\"%s\",\"%s\",\"not-an-id\"]}".formatted(orderId, unknown)))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Content-Type", "application/json"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("orderIds[1]"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("orderIds[2]"));
    }

    @Test
    void anUnknownOrderIsJson404EvenWhenOnlyPdfIsAccepted() throws Exception {
        for (String path : List.of("/api/v1/orders/" + new ObjectId() + "/invoice", "/api/v1/orders/nope/packing-slip")) {
            mockMvc.perform(get(path).header("Authorization", owner.bearer()).accept(MediaType.APPLICATION_PDF))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string("Content-Type", "application/json"))
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        }
    }

    @Test
    void permissions() throws Exception {
        String bulk = "{\"type\":\"INVOICE\",\"orderIds\":[\"%s\"]}".formatted(orderId);
        String packer = bearerForStaff(owner.shopId(), Role.PACKER);
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/packing-slip").header("Authorization", packer))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/invoice").header("Authorization", packer))
                .andExpect(status().isOk());

        String noOrderView = bearerForStaff(owner.shopId(), Role.ACCOUNTANT, Set.of(Permission.REPORT_VIEW));
        String admin = bearerForStaff(null, Role.PLATFORM_ADMIN, Set.of());
        for (String bearer : List.of(noOrderView, admin)) {
            mockMvc.perform(get("/api/v1/orders/" + orderId + "/invoice").header("Authorization", bearer))
                    .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
            mockMvc.perform(get("/api/v1/orders/" + orderId + "/packing-slip").header("Authorization", bearer))
                    .andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON).content(bulk))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/orders/" + orderId + "/invoice")).andExpect(status().isUnauthorized());
    }
}
