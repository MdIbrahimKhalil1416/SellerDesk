package com.sellerdesk;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.clearInvocations;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.sellerdesk.common.config.AppProperties;
import com.sellerdesk.common.security.JwtService;
import com.sellerdesk.common.security.Role;
import com.sellerdesk.common.security.TenantContext;
import com.sellerdesk.product.ProductTestApi;
import com.sellerdesk.shop.ShopTestApi;
import com.sellerdesk.staff.StaffTestApi;
import com.sellerdesk.testsupport.MongoIntegrationTestBase;
import com.sellerdesk.testsupport.TestImages;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Proves that one shop can never see or change another shop's data (docs/SECURITY.md §4–5).
 *
 * <p>Every test starts with two real, verified shops, A and B, created through the real
 * register → email code → verify flow with unique emails. The database is wiped before each test
 * by {@link MongoIntegrationTestBase}.
 *
 * <h2>Adding a new tenant-owned module (staff, product, inventory, customer, order, courier, returns, cod, notification, analytics, invoice, expense, profit)</h2>
 * Every new module <b>must</b> add a {@code @Nested} class at the bottom of this file, following
 * the template in {@link CrossTenantById}:
 * <ol>
 *   <li>Create a record in shop B through the API with {@code shopB.bearer()}.</li>
 *   <li>For <b>every</b> endpoint with an {@code {id}}: call it as A with B's id via
 *       {@link #assertHiddenFromOtherShop}: expect {@code 404} (never 403: ids must not be probeable),
 *       and B's record must be unchanged.</li>
 *   <li>For every list endpoint: A's list contains none of B's records.</li>
 *   <li>For every create endpoint: send {@code "shopId": "<B>"} in the body as A; the record must
 *       be saved with A's shopId.</li>
 *   <li>Every referenced id (customerId, variantId...) from shop B must give {@code 404}.</li>
 * </ol>
 * The shop itself has no {@code {id}} endpoints ({@link ShopSettings}): there the shop always
 * comes from the token.
 */
class TenantIsolationTest extends MongoIntegrationTestBase {

    @Autowired
    private AppProperties appProperties;

    @Autowired
    private org.springframework.context.ApplicationContext applicationContext;

    private TestOwner shopA;
    private TestOwner shopB;

    @BeforeEach
    void createTwoShops() throws Exception {
        shopA = createVerifiedOwner("tenant-a");
        shopB = createVerifiedOwner("tenant-b");
        assertThat(shopA.shopId()).isNotEqualTo(shopB.shopId());
    }

    /** No request may leave its shopId behind on the (reused) thread. */
    @AfterEach
    void tenantContextIsEmptyAfterTheTest() {
        assertThat(TenantContext.getShopId()).isNull();
    }

    // ==== 1. Each owner sees only their own shop =====================================

    @Nested
    class OwnShopOnly {

        @Test
        void ownerAGetsShopAFromShopEndpoint() throws Exception {
            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(shopA.shopId()))
                    .andExpect(jsonPath("$.name").value(shopA.shopName()));
        }

        @Test
        void ownerAGetsShopAFromMe() throws Exception {
            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.user.id").value(shopA.userId()))
                    .andExpect(jsonPath("$.user.email").value(shopA.email()))
                    .andExpect(jsonPath("$.shop.id").value(shopA.shopId()));
        }

        @Test
        void ownerBGetsShopB() throws Exception {
            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopB.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(shopB.shopId()));
            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", shopB.bearer()))
                    .andExpect(jsonPath("$.shop.id").value(shopB.shopId()));
        }

        @Test
        void responsesNeverContainTheOtherShop() throws Exception {
            String shopBody = body(get("/api/v1/shop").header("Authorization", shopA.bearer()));
            String meBody = body(get("/api/v1/auth/me").header("Authorization", shopA.bearer()));

            assertThat(shopBody).doesNotContain(shopB.shopId()).doesNotContain(shopB.shopName());
            assertThat(meBody).doesNotContain(shopB.shopId()).doesNotContain(shopB.email());
        }
    }

    // ==== 2. Forged and expired tokens =================================================

    @Nested
    class ForgedTokens {

        @Test
        void shopIdClaimChangedToShopBWithOriginalSignatureIs401() throws Exception {
            String forged = replaceInPayload(shopA.accessToken(), shopA.shopId(), shopB.shopId());

            mockMvc.perform(get("/api/v1/shop").header("Authorization", "Bearer " + forged))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }

        @Test
        void tokenSignedWithAnotherSecretIs401() throws Exception {
            JwtService attacker = new JwtService(
                    TestFixtures.properties("attacker-secret-attacker-secret-0123456789"), Clock.systemUTC());
            String forged = attacker.generateAccessToken(shopA.userId(), shopB.shopId(), Role.SHOP_OWNER,
                    Role.SHOP_OWNER.defaultPermissions(), 0);

            mockMvc.perform(get("/api/v1/shop").header("Authorization", "Bearer " + forged))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }

        /**
         * Even a token signed with the real key is refused when its shopId differs from the user's
         * shop in the database (second line of defense if the key ever leaked or a bug issued it).
         */
        @Test
        void correctlySignedTokenWithAnotherUsersShopIdIs401() throws Exception {
            String wrongShop = jwtService.generateAccessToken(shopA.userId(), shopB.shopId(), Role.SHOP_OWNER,
                    Role.SHOP_OWNER.defaultPermissions(), 0);

            mockMvc.perform(get("/api/v1/shop").header("Authorization", "Bearer " + wrongShop))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }

        @Test
        void expiredAccessTokenIs401TokenExpired() throws Exception {
            JwtService anHourAgo = new JwtService(appProperties,
                    Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC));
            String expired = anHourAgo.generateAccessToken(shopA.userId(), shopA.shopId(), Role.SHOP_OWNER,
                    Role.SHOP_OWNER.defaultPermissions(), 0);

            mockMvc.perform(get("/api/v1/shop").header("Authorization", "Bearer " + expired))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
        }

        @Test
        void refreshTokenUsedAsAccessTokenIs401() throws Exception {
            mockMvc.perform(get("/api/v1/shop").header("Authorization", "Bearer " + shopA.refreshCookie().getValue()))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }
    }

    // ==== 3. Revocation: tokenVersion is checked for access tokens on every request ===

    @Nested
    class Revocation {

        @Test
        void accessTokenIssuedBeforeLogoutIs401() throws Exception {
            mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", shopA.bearer()))
                    .andExpect(status().isNoContent());

            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopA.bearer()))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }

        @Test
        void accessTokenIssuedBeforePasswordResetIs401() throws Exception {
            clearInvocations(mailSender); // so the next code read is the reset code, not the verification one
            mockMvc.perform(post("/api/v1/auth/password/forgot").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"" + shopA.email() + "\"}"))
                    .andExpect(status().isAccepted());
            String code = awaitEmailedCode(shopA.email());
            mockMvc.perform(post("/api/v1/auth/password/reset").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"email\":\"%s\",\"code\":\"%s\",\"newPassword\":\"changed2026x\"}"
                                    .formatted(shopA.email(), code)))
                    .andExpect(status().isNoContent());

            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopA.bearer()))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
        }

        @Test
        void logoutOfShopADoesNotAffectShopB() throws Exception {
            mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", shopA.bearer()))
                    .andExpect(status().isNoContent());

            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopB.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(shopB.shopId()));
        }
    }

    // ==== 4. shopId from the request is ignored: it always comes from the token ========

    @Nested
    class ShopIdFromRequestIsIgnored {

        @Test
        void shopIdQueryParameterIsIgnored() throws Exception {
            mockMvc.perform(get("/api/v1/shop").param("shopId", shopB.shopId()).header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(shopA.shopId()));
            mockMvc.perform(get("/api/v1/auth/me").param("shopId", shopB.shopId()).header("Authorization", shopA.bearer()))
                    .andExpect(jsonPath("$.shop.id").value(shopA.shopId()));
        }

        @Test
        void shopIdHeaderIsIgnored() throws Exception {
            mockMvc.perform(get("/api/v1/shop").header("X-Shop-Id", shopB.shopId()).header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(shopA.shopId()));
        }

        @Test
        void shopIdInLogoutBodyDoesNotLogOutShopB() throws Exception {
            mockMvc.perform(post("/api/v1/auth/logout").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"shopId\":\"%s\",\"userId\":\"%s\"}".formatted(shopB.shopId(), shopB.userId())))
                    .andExpect(status().isNoContent());

            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopB.bearer())).andExpect(status().isOk());
            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopA.bearer())).andExpect(status().isUnauthorized());
        }

        /** A new registration cannot attach itself to shop B or pick its own role/status. */
        @Test
        void shopIdRoleAndStatusInRegistrationBodyAreIgnored() throws Exception {
            String email = uniqueEmail("intruder");
            mockMvc.perform(post("/api/v1/auth/register-shop").contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"ownerName":"Intruder","email":"%s","password":"intrude2026x",
                                     "shopName":"%s","shopPhone":"01812345678",
                                     "shopId":"%s","role":"PLATFORM_ADMIN","status":"ACTIVE",
                                     "permissions":["STAFF_MANAGE"]}
                                    """.formatted(email, uniqueName("Intruder Shop"), shopB.shopId())))
                    .andExpect(status().isCreated());

            Query intruder = new Query(Criteria.where("email").is(email));
            org.bson.Document user = mongoTemplate.findOne(intruder, org.bson.Document.class, "users");
            assertThat(user).isNotNull();
            assertThat(user.get("shopId").toString()).isNotEqualTo(shopB.shopId());
            assertThat(user.getString("role")).isEqualTo("SHOP_OWNER");
            assertThat(user.getString("status")).isEqualTo("PENDING_VERIFICATION");

            // Shop B still has exactly one user: its real owner.
            long usersOfB = mongoTemplate.count(new Query(Criteria.where("shopId")
                    .is(new org.bson.types.ObjectId(shopB.shopId()))), "users");
            assertThat(usersOfB).isOne();
        }
    }

    // ==== 5. No TenantContext leak between requests ===================================

    @Nested
    class NoContextLeak {

        @Test
        void tenantContextIsEmptyAfterEveryKindOfRequest() throws Exception {
            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopA.bearer()));
            assertThat(TenantContext.getShopId()).isNull();

            mockMvc.perform(get("/api/v1/shop").header("Authorization", "Bearer not.a.token"));
            assertThat(TenantContext.getShopId()).isNull();

            mockMvc.perform(get("/api/v1/shop"));
            assertThat(TenantContext.getShopId()).isNull();
        }

        @Test
        void alternatingShopsAlwaysGetTheirOwnShop() throws Exception {
            // MockMvc runs every request on this same thread: exactly the "reused thread" case.
            for (int i = 0; i < 3; i++) {
                for (TestOwner owner : new TestOwner[] {shopA, shopB}) {
                    mockMvc.perform(get("/api/v1/shop").header("Authorization", owner.bearer()))
                            .andExpect(jsonPath("$.id").value(owner.shopId()));
                }
            }
        }

        @Test
        void anonymousRequestRightAfterShopAGetsNothingOfShopA() throws Exception {
            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopA.bearer())).andExpect(status().isOk());

            mockMvc.perform(get("/api/v1/shop"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.id").doesNotExist());
        }
    }

    // ==== 6. Cross-tenant access by id (one @Nested class per module) ==================

    /**
     * Template for tenant-owned modules. No module has {@code {id}} endpoints yet; each one adds
     * its own class here when it is built, for example:
     *
     * <pre>{@code
     * @Nested
     * class Products {
     *     @Test
     *     void otherShopsProductIsNotFound() throws Exception {
     *         String productOfB = createProductAs(shopB);                 // via POST /api/v1/products
     *         assertHiddenFromOtherShop("/api/v1/products/" + productOfB);  // GET as A → 404, as B → 200
     *         // also PUT / PATCH / DELETE / action endpoints as A → 404, then B's product unchanged
     *     }
     * }
     * }</pre>
     *
     * Done: {@link Products}, {@link Staff}, {@link Inventory}, {@link Customers}, {@link Orders}.
     */
    @Nested
    class CrossTenantById {
    }

    // ==== 7. Products ==================================================================

    @Nested
    class Products {

        private ProductTestApi api;
        private String productOfB;
        private String variantOfB;
        private String imageOfB;

        @BeforeEach
        void shopBHasAProductWithAnImage() throws Exception {
            api = new ProductTestApi(mockMvc);
            String created = api.createOk(shopB.bearer(), ProductTestApi.productJson("Beta Tee", "B Category", "B-SKU-1"));
            productOfB = ProductTestApi.id(created);
            variantOfB = ProductTestApi.variantId(created, 0);
            imageOfB = ProductTestApi.imageId(api.uploadOk(shopB.bearer(), productOfB), 0);
        }

        @Test
        void otherShopsProductIsNotFoundOnEveryIdEndpoint() throws Exception {
            org.bson.Document before = productDocument(productOfB);
            assertHiddenFromOtherShop("/api/v1/products/" + productOfB);

            String json = MediaType.APPLICATION_JSON_VALUE;
            assertNotFoundForA(put("/api/v1/products/{id}", productOfB).contentType(json)
                    .content("{\"name\":\"Hacked\",\"version\":1}"));
            assertNotFoundForA(patch("/api/v1/products/{id}/status", productOfB).contentType(json)
                    .content("{\"status\":\"ARCHIVED\",\"version\":1}"));
            assertNotFoundForA(post("/api/v1/products/{id}/variants", productOfB).contentType(json)
                    .content("{\"sku\":\"HACK-1\",\"price\":1,\"version\":1}"));
            assertNotFoundForA(patch("/api/v1/products/{id}/variants/{v}", productOfB, variantOfB).contentType(json)
                    .content("{\"price\":1,\"version\":1}"));
            assertNotFoundForA(multipart("/api/v1/products/{id}/images", productOfB)
                    .file(new MockMultipartFile("file", "a.png", "image/png", TestImages.png())));
            assertNotFoundForA(delete("/api/v1/products/{id}/images/{imageId}", productOfB, imageOfB));
            assertNotFoundForA(put("/api/v1/products/{id}/images/order", productOfB).contentType(json)
                    .content("{\"imageIds\":[\"" + imageOfB + "\"],\"version\":1}"));
            assertNotFoundForA(delete("/api/v1/products/{id}", productOfB));

            assertThat(productDocument(productOfB)).isEqualTo(before);
            assertThat(imageStorage.uploads()).hasSize(1); // only B's own upload
            assertThat(imageStorage.deletes()).isEmpty();
        }

        @Test
        void variantAndImageIdsOfShopBAreNotFoundOnShopAsProduct() throws Exception {
            String productOfA = ProductTestApi.id(api.createOk(shopA.bearer(), "Alpha Tee", "A-SKU-1"));
            String json = MediaType.APPLICATION_JSON_VALUE;

            assertNotFoundForA(patch("/api/v1/products/{id}/variants/{v}", productOfA, variantOfB).contentType(json)
                    .content("{\"price\":1,\"version\":0}"));
            assertNotFoundForA(delete("/api/v1/products/{id}/images/{imageId}", productOfA, imageOfB));
            assertThat(imageStorage.deletes()).isEmpty();
        }

        @Test
        void listsLookupAndCategoriesShowOnlyOwnProducts() throws Exception {
            api.createOk(shopA.bearer(), ProductTestApi.productJson("Alpha Tee", "A Category", "A-SKU-1"));
            // B also has a product whose name and SKU would match A's searches.
            api.createOk(shopB.bearer(), ProductTestApi.productJson("Alpha Bravo", "A Category", "SHARED-Q"));

            String all = body(get("/api/v1/products?status=ALL").header("Authorization", shopA.bearer()));
            assertThat(all).contains("Alpha Tee").doesNotContain("Beta Tee").doesNotContain("Alpha Bravo");
            String byName = body(get("/api/v1/products?q=alpha").header("Authorization", shopA.bearer()));
            assertThat(byName).contains("Alpha Tee").doesNotContain("Alpha Bravo");
            String bySku = body(get("/api/v1/products?q=SHARED-Q").header("Authorization", shopA.bearer()));
            assertThat(bySku).contains("\"totalElements\":0");
            String bySkuOfB = body(get("/api/v1/products?q=B-SKU-1").header("Authorization", shopA.bearer()));
            assertThat(bySkuOfB).contains("\"totalElements\":0");

            String lookup = body(get("/api/v1/products/lookup").header("Authorization", shopA.bearer()));
            assertThat(lookup).contains("Alpha Tee").doesNotContain("Beta Tee").doesNotContain("Alpha Bravo");
            String categories = body(get("/api/v1/products/categories").header("Authorization", shopA.bearer()));
            assertThat(categories).contains("A Category").doesNotContain("B Category").contains("\"productCount\":1");
        }

        @Test
        void shopIdInCreateAndUpdateBodyIsIgnored() throws Exception {
            String created = api.createOk(shopA.bearer(), """
                    {"name":"Sneaky","shopId":"%s","variants":[{"sku":"SNEAK-1","price":100,"shopId":"%s"}]}"""
                    .formatted(shopB.shopId(), shopB.shopId()));
            String productId = ProductTestApi.id(created);
            assertThat(productDocument(productId).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));

            mockMvc.perform(put("/api/v1/products/{id}", productId).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Still A\",\"shopId\":\"%s\",\"version\":0}".formatted(shopB.shopId())))
                    .andExpect(status().isOk());
            assertThat(productDocument(productId).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            mockMvc.perform(get("/api/v1/products/{id}", productId).header("Authorization", shopB.bearer()))
                    .andExpect(status().isNotFound());
        }

        @Test
        void skuOwnedByShopBDoesNotBlockShopA() throws Exception {
            api.createOk(shopA.bearer(), "Same SKU in A", "B-SKU-1");
        }

        private void assertNotFoundForA(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
            String body = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(shopB.shopId()).doesNotContain("Beta Tee");
        }

        private org.bson.Document productDocument(String productId) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(productId), org.bson.Document.class, "products");
        }
    }

    // ==== 8. Staff =====================================================================

    @Nested
    class Staff {

        private StaffTestApi api;
        private StaffTestApi.Member memberOfB;
        private String invitationOfB;
        private String invitedEmailOfB;

        @BeforeEach
        void shopBHasAMemberAndAPendingInvitation() throws Exception {
            setShopPlan(shopA.shopId(), "PRO");
            setShopPlan(shopB.shopId(), "PRO");
            api = new StaffTestApi(mockMvc, mailSender);
            memberOfB = api.inviteAndAccept(shopB.bearer(), uniqueEmail("beta-member"), "PACKER");
            invitedEmailOfB = uniqueEmail("beta-invited");
            invitationOfB = api.invite(shopB.bearer(), invitedEmailOfB, "MODERATOR");
        }

        @Test
        void otherShopsMemberIsNotFoundOnEveryIdEndpoint() throws Exception {
            org.bson.Document memberBefore = document("users", memberOfB.userId());
            org.bson.Document ownerBBefore = document("users", shopB.userId());
            assertHiddenFromOtherShop("/api/v1/staff/" + memberOfB.userId());
            assertHiddenFromOtherShop("/api/v1/staff/" + shopB.userId());

            String json = MediaType.APPLICATION_JSON_VALUE;
            for (String userId : new String[] {memberOfB.userId(), shopB.userId()}) {
                assertNotFoundForA(patch("/api/v1/staff/{id}", userId).contentType(json).content("{\"role\":\"MODERATOR\"}"));
                assertNotFoundForA(patch("/api/v1/staff/{id}/status", userId).contentType(json)
                        .content("{\"status\":\"DISABLED\"}"));
            }

            assertThat(document("users", memberOfB.userId())).isEqualTo(memberBefore);
            assertThat(document("users", shopB.userId())).isEqualTo(ownerBBefore);
            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", memberOfB.bearer())).andExpect(status().isOk());
        }

        @Test
        void otherShopsInvitationIsNotFoundForResendAndCancel() throws Exception {
            org.bson.Document before = document("staff_invitations", invitationOfB);

            assertNotFoundForA(post("/api/v1/staff/invitations/{id}/resend", invitationOfB));
            assertNotFoundForA(delete("/api/v1/staff/invitations/{id}", invitationOfB));

            // Same token hash, send count and status: nothing was resent or cancelled.
            assertThat(document("staff_invitations", invitationOfB)).isEqualTo(before);
        }

        @Test
        void listShowsOnlyOwnMembersAndInvitations() throws Exception {
            String invitationOfA = api.invite(shopA.bearer(), uniqueEmail("alpha-invited"), "PACKER");

            String all = body(get("/api/v1/staff").header("Authorization", shopA.bearer()));
            assertThat(all).contains(shopA.userId()).contains(invitationOfA)
                    .doesNotContain(shopB.userId()).doesNotContain(memberOfB.userId()).doesNotContain(invitationOfB)
                    .doesNotContain(shopB.email()).contains("\"totalElements\":2");

            // Searches that match only B's records find nothing for A.
            for (String q : new String[] {"beta", memberOfB.email(), invitedEmailOfB, "tenant-b"}) {
                String found = body(get("/api/v1/staff").param("q", q).header("Authorization", shopA.bearer()));
                assertThat(found).as(q).contains("\"totalElements\":0");
            }
            for (String status : new String[] {"ACTIVE", "INVITED", "DISABLED", "EXPIRED"}) {
                String found = body(get("/api/v1/staff").param("status", status).header("Authorization", shopA.bearer()));
                assertThat(found).doesNotContain(memberOfB.userId()).doesNotContain(invitationOfB);
            }
        }

        @Test
        void sameEmailInvitedByBothShopsIsSeparateAndFirstAcceptWins() throws Exception {
            String email = uniqueEmail("both");
            api.invite(shopB.bearer(), email, "PACKER");
            String tokenFromB = api.awaitInviteToken(email);
            api.invite(shopA.bearer(), email, "ACCOUNTANT");
            String tokenFromA = api.awaitInviteToken(email, tokenFromB);

            api.accept(tokenFromA, "Both");
            mockMvc.perform(post("/api/v1/auth/invitations/accept").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"token\":\"%s\",\"name\":\"Both\",\"password\":\"both2026pass\"}".formatted(tokenFromB)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
        }

        @Test
        void shopIdInInviteAndPatchBodyIsIgnored() throws Exception {
            String email = uniqueEmail("sneaky");
            String created = bodyWithStatus(post("/api/v1/staff/invitations").header("Authorization", shopA.bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"%s\",\"role\":\"PACKER\",\"shopId\":\"%s\"}".formatted(email, shopB.shopId())),
                    201);
            String invitationId = com.jayway.jsonpath.JsonPath.read(created, "$.id");
            assertThat(document("staff_invitations", invitationId).get("shopId"))
                    .isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));

            StaffTestApi.Member memberOfA = api.inviteAndAccept(shopA.bearer(), uniqueEmail("alpha-member"), "PACKER");
            mockMvc.perform(patch("/api/v1/staff/{id}", memberOfA.userId()).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"role\":\"MODERATOR\",\"shopId\":\"%s\"}".formatted(shopB.shopId())))
                    .andExpect(status().isOk());
            assertThat(document("users", memberOfA.userId()).get("shopId"))
                    .isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            mockMvc.perform(get("/api/v1/staff/{id}", memberOfA.userId()).header("Authorization", shopB.bearer()))
                    .andExpect(status().isNotFound());
        }

        @Test
        void acceptingShopAsInvitationCreatesUserInShopAWhateverTheBodySays() throws Exception {
            String email = uniqueEmail("joiner");
            api.invite(shopA.bearer(), email, "PACKER");
            String token = api.awaitInviteToken(email);

            String body = bodyWithStatus(post("/api/v1/auth/invitations/accept").contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"token":"%s","name":"Joiner","password":"join2026pass",
                             "shopId":"%s","role":"SHOP_OWNER","email":"evil@example.com","permissions":["STAFF_MANAGE"]}
                            """.formatted(token, shopB.shopId())), 200);
            String userId = com.jayway.jsonpath.JsonPath.read(body, "$.user.id");
            org.bson.Document user = document("users", userId);
            assertThat(user.get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            assertThat(user.getString("role")).isEqualTo("PACKER");
            assertThat(user.getString("email")).isEqualTo(email);
            assertThat(user.getList("permissions", String.class)).doesNotContain("STAFF_MANAGE");
        }

        private void assertNotFoundForA(org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
            String body = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(shopB.shopId()).doesNotContain(memberOfB.email());
        }

        private org.bson.Document document(String collection, String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, collection);
        }

        private String bodyWithStatus(MockHttpServletRequestBuilder request, int expectedStatus) throws Exception {
            return mockMvc.perform(request).andExpect(status().is(expectedStatus))
                    .andReturn().getResponse().getContentAsString();
        }
    }

    /**
     * Shop settings ({@code PUT /shop}, {@code PUT/DELETE /shop/logo}). There is no
     * {@code /shop/{id}}: the shop is always the one in the token, so the attacks left are a
     * {@code shopId} smuggled into the body, query or header, and a cache shared across shops.
     */
    @Nested
    class ShopSettings {

        private org.bson.Document storedShop(TestOwner owner) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(owner.shopId()), org.bson.Document.class, "shops");
        }

        @Test
        void shopIdOfBInBodyQueryAndHeaderChangesOnlyShopA() throws Exception {
            org.bson.Document shopBBefore = storedShop(shopB);
            String json = ShopTestApi.updateJson("Changed By A", "01812345678", "AAA")
                    .replaceFirst("\\{", "{\"shopId\":\"" + shopB.shopId() + "\",\"id\":\"" + shopB.shopId() + "\",");

            mockMvc.perform(ShopTestApi.update(json).param("shopId", shopB.shopId()).header("X-Shop-Id", shopB.shopId())
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(shopA.shopId()))
                    .andExpect(jsonPath("$.name").value("Changed By A"));

            assertThat(storedShop(shopA).getString("name")).isEqualTo("Changed By A");
            assertThat(storedShop(shopB)).isEqualTo(shopBBefore);
            mockMvc.perform(get("/api/v1/shop").header("Authorization", shopB.bearer()))
                    .andExpect(jsonPath("$.name").value(shopB.shopName()))
                    .andExpect(jsonPath("$.settings.orderNumberPrefix").value("SD"));
        }

        @Test
        void logoOfAIsStoredForAAndNeverTouchesB() throws Exception {
            mockMvc.perform(ShopTestApi.uploadLogo(TestImages.png()).header("Authorization", shopB.bearer()))
                    .andExpect(status().isOk());
            org.bson.Document shopBBefore = storedShop(shopB);

            mockMvc.perform(ShopTestApi.uploadLogo(TestImages.png()).param("shopId", shopB.shopId())
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk());
            assertThat(storedShop(shopA).get("logo", org.bson.Document.class).getString("publicId"))
                    .startsWith("sellerdesk/" + shopA.shopId() + "/logo/");

            // A removes "its" logo: B's logo and file stay.
            mockMvc.perform(delete("/api/v1/shop/logo").param("shopId", shopB.shopId())
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk());
            assertThat(storedShop(shopB)).isEqualTo(shopBBefore);
            String logoOfB = shopBBefore.get("logo", org.bson.Document.class).getString("publicId");
            Thread.sleep(200); // give the async cleanup listener a chance to (wrongly) run
            assertThat(imageStorage.deletes()).doesNotContain(logoOfB);
        }

        @Test
        void cachedSettingsArePerShop() throws Exception {
            com.sellerdesk.shop.service.ShopSettingsLookup lookup =
                    applicationContext.getBean(com.sellerdesk.shop.service.ShopSettingsLookup.class);
            assertThat(lookup.forShop(shopA.shopId()).orderNumberPrefix()).isEqualTo("SD");

            mockMvc.perform(ShopTestApi.update(ShopTestApi.updateJson("Shop B", "01812345678", "BBB"))
                            .header("Authorization", shopB.bearer()))
                    .andExpect(status().isOk());

            assertThat(lookup.forShop(shopB.shopId()).orderNumberPrefix()).isEqualTo("BBB");
            assertThat(lookup.forShop(shopA.shopId()).orderNumberPrefix()).isEqualTo("SD");
        }
    }

    // ==== 9. Inventory ==================================================================

    /**
     * Stock and movements (docs/modules/INVENTORY.md §8). The variant id in the path is the only
     * id the inventory endpoints take; B's id must look exactly like an unknown one to A.
     */
    @Nested
    class Inventory {

        private ProductTestApi products;
        private com.sellerdesk.inventory.InventoryTestApi inventory;
        private String productOfB;
        private String variantOfB;

        @BeforeEach
        void shopBHasStock() throws Exception {
            products = new ProductTestApi(mockMvc);
            inventory = new com.sellerdesk.inventory.InventoryTestApi(mockMvc);
            String created = products.createOk(shopB.bearer(), ProductTestApi.productJson("Beta Socks", null, "B-SOCK-1"));
            productOfB = ProductTestApi.id(created);
            variantOfB = ProductTestApi.variantId(created, 0);
            inventory.restockOk(shopB.bearer(), variantOfB, 3); // 3 available: also "low" for B
        }

        @Test
        void otherShopsVariantIsNotFoundOnEveryIdEndpointAndNothingIsWritten() throws Exception {
            org.bson.Document before = document("products", productOfB);
            long movementsBefore = mongoTemplate.count(new Query(), "stock_movements");

            assertHiddenFromOtherShop("/api/v1/inventory/variants/" + variantOfB);
            assertNotFoundForA(com.sellerdesk.inventory.InventoryTestApi.restockRequest(variantOfB,
                    com.sellerdesk.inventory.InventoryTestApi.restockJson(5, java.util.UUID.randomUUID().toString())));
            assertNotFoundForA(com.sellerdesk.inventory.InventoryTestApi.adjustRequest(variantOfB,
                    com.sellerdesk.inventory.InventoryTestApi.adjustJson(-1, "LOST", null, java.util.UUID.randomUUID().toString())));

            assertThat(document("products", productOfB)).isEqualTo(before);
            assertThat(mongoTemplate.count(new Query(), "stock_movements")).isEqualTo(movementsBefore);
        }

        @Test
        void listsLowStockAndHistoryShowOnlyOwnData() throws Exception {
            String created = products.createOk(shopA.bearer(), ProductTestApi.productJson("Alpha Socks", null, "A-SOCK-1"));
            String variantOfA = ProductTestApi.variantId(created, 0);
            inventory.restockOk(shopA.bearer(), variantOfA, 2);

            String list = body(get("/api/v1/inventory?includeInactive=true").header("Authorization", shopA.bearer()));
            assertThat(list).contains("A-SOCK-1").doesNotContain("B-SOCK-1").doesNotContain(variantOfB)
                    .contains("\"totalElements\":1");
            String low = body(get("/api/v1/inventory/low-stock").header("Authorization", shopA.bearer()));
            assertThat(low).contains("A-SOCK-1").doesNotContain("B-SOCK-1");
            String history = body(get("/api/v1/inventory/movements").header("Authorization", shopA.bearer()));
            assertThat(history).contains("A-SOCK-1").doesNotContain("B-SOCK-1").contains("\"totalElements\":1");

            // Search and filters with B's SKU / ids: empty, never B's rows.
            for (String url : new String[] {
                    "/api/v1/inventory?q=B-SOCK-1", "/api/v1/inventory?q=beta",
                    "/api/v1/inventory/movements?variantId=" + variantOfB,
                    "/api/v1/inventory/movements?productId=" + productOfB}) {
                assertThat(body(get(url).header("Authorization", shopA.bearer()))).as(url)
                        .contains("\"totalElements\":0").doesNotContain("B-SOCK-1");
            }
        }

        @Test
        void shopIdAndProductIdInTheBodyAreIgnored() throws Exception {
            String created = products.createOk(shopA.bearer(), ProductTestApi.productJson("Alpha Cap", null, "A-CAP-1"));
            String productOfA = ProductTestApi.id(created);
            String variantOfA = ProductTestApi.variantId(created, 0);
            org.bson.Document bBefore = document("products", productOfB);

            String json = ("{\"quantity\":4,\"shopId\":\"%s\",\"productId\":\"%s\",\"variantId\":\"%s\","
                    + "\"requestId\":\"%s\"}").formatted(shopB.shopId(), productOfB, variantOfB, java.util.UUID.randomUUID());
            mockMvc.perform(com.sellerdesk.inventory.InventoryTestApi.restockRequest(variantOfA, json)
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.movement.productId").value(productOfA))
                    .andExpect(jsonPath("$.movement.variantId").value(variantOfA));

            org.bson.Document movement = mongoTemplate.findOne(new Query(Criteria.where("variantId")
                    .is(new org.bson.types.ObjectId(variantOfA))), org.bson.Document.class, "stock_movements");
            assertThat(movement.get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            assertThat(document("products", productOfB)).isEqualTo(bBefore);
        }

        @Test
        void aRequestIdUsedByShopBDoesNotBlockShopA() throws Exception {
            String requestId = java.util.UUID.randomUUID().toString();
            mockMvc.perform(com.sellerdesk.inventory.InventoryTestApi.restockRequest(variantOfB,
                            com.sellerdesk.inventory.InventoryTestApi.restockJson(1, requestId))
                            .header("Authorization", shopB.bearer()))
                    .andExpect(status().isCreated());

            String variantOfA = ProductTestApi.variantId(
                    products.createOk(shopA.bearer(), ProductTestApi.productJson("Alpha Hat", null, "A-HAT-1")), 0);
            mockMvc.perform(com.sellerdesk.inventory.InventoryTestApi.restockRequest(variantOfA,
                            com.sellerdesk.inventory.InventoryTestApi.restockJson(1, requestId))
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.movement.variantId").value(variantOfA))
                    .andExpect(jsonPath("$.movement.type").value("INITIAL"));
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId()).doesNotContain("B-SOCK-1");
        }

        private org.bson.Document document(String collection, String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, collection);
        }
    }

    // ==== 10. Customers =================================================================

    /**
     * Customers (docs/modules/CUSTOMER.md §7). Ids of another shop must look like unknown ids,
     * the same phone may exist in both shops, and phone lookup / search never cross shops.
     */
    @Nested
    class Customers {

        private com.sellerdesk.customer.CustomerTestApi api;
        private String customerOfB;
        private String addressOfB;

        @BeforeEach
        void shopBHasACustomer() throws Exception {
            api = new com.sellerdesk.customer.CustomerTestApi(mockMvc);
            String created = api.createOk(shopB.bearer(), "Beta Buyer", "01712345678");
            customerOfB = com.sellerdesk.customer.CustomerTestApi.id(created);
            addressOfB = com.sellerdesk.customer.CustomerTestApi.addressId(created, 0);
        }

        @Test
        void otherShopsCustomerIsNotFoundOnEveryIdEndpoint() throws Exception {
            org.bson.Document before = customerDocument(customerOfB);
            assertHiddenFromOtherShop("/api/v1/customers/" + customerOfB);

            String json = MediaType.APPLICATION_JSON_VALUE;
            assertNotFoundForA(put("/api/v1/customers/{id}", customerOfB).contentType(json)
                    .content("{\"name\":\"Hacked\",\"phone\":\"01712345678\",\"version\":0}"));
            assertNotFoundForA(patch("/api/v1/customers/{id}/status", customerOfB).contentType(json)
                    .content("{\"status\":\"ARCHIVED\",\"version\":0}"));
            assertNotFoundForA(post("/api/v1/customers/{id}/addresses", customerOfB).contentType(json)
                    .content(com.sellerdesk.customer.CustomerTestApi.addressJson("Hacked", true)));
            assertNotFoundForA(put("/api/v1/customers/{id}/addresses/{a}", customerOfB, addressOfB).contentType(json)
                    .content(com.sellerdesk.customer.CustomerTestApi.addressJson("Hacked", true)));
            assertNotFoundForA(delete("/api/v1/customers/{id}/addresses/{a}", customerOfB, addressOfB));

            assertThat(customerDocument(customerOfB)).isEqualTo(before);
        }

        @Test
        void addressIdOfShopBIsNotFoundOnShopAsCustomer() throws Exception {
            String customerOfA = com.sellerdesk.customer.CustomerTestApi.id(api.createOk(shopA.bearer(), "Alpha Buyer", "01812345678"));
            String json = MediaType.APPLICATION_JSON_VALUE;

            assertNotFoundForA(put("/api/v1/customers/{id}/addresses/{a}", customerOfA, addressOfB).contentType(json)
                    .content(com.sellerdesk.customer.CustomerTestApi.addressJson("X", false)));
            assertNotFoundForA(delete("/api/v1/customers/{id}/addresses/{a}", customerOfA, addressOfB));
        }

        @Test
        void listSearchLookupAndTagsShowOnlyOwnCustomers() throws Exception {
            mockMvc.perform(put("/api/v1/customers/{id}", customerOfB).header("Authorization", shopB.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Beta Buyer\",\"phone\":\"01712345678\",\"tags\":[\"B-ONLY\"],\"version\":0}"))
                    .andExpect(status().isOk());
            api.createOk(shopA.bearer(), "Alpha Buyer", "01812345678");

            String all = body(get("/api/v1/customers?status=ALL").header("Authorization", shopA.bearer()));
            assertThat(all).contains("Alpha Buyer").doesNotContain("Beta Buyer").doesNotContain(customerOfB)
                    .contains("\"totalElements\":1");
            for (String q : new String[] {"Beta", "0171", "5678", "01712345678"}) {
                String found = body(get("/api/v1/customers").param("q", q).header("Authorization", shopA.bearer()));
                assertThat(found).as(q).doesNotContain("Beta Buyer");
            }
            String tags = body(get("/api/v1/customers/tags").header("Authorization", shopA.bearer()));
            assertThat(tags).doesNotContain("B-ONLY");

            String lookup = mockMvc.perform(get("/api/v1/customers/lookup").param("phone", "01712345678")
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andReturn().getResponse().getContentAsString();
            assertThat(lookup).doesNotContain("Beta Buyer").doesNotContain(customerOfB);
        }

        @Test
        void shopIdInBodyIsIgnoredAndBsPhoneIsFreeForA() throws Exception {
            String created = api.createOk(shopA.bearer(), "Alpha Same Phone", "01712345678");
            String customerOfA = com.sellerdesk.customer.CustomerTestApi.id(created);
            assertThat(customerDocument(customerOfA).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));

            String sneaky = api.create(shopA.bearer(), """
                            {"name":"Sneaky","phone":"01912345678","shopId":"%s"}""".formatted(shopB.shopId()))
                    .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
            String sneakyId = com.sellerdesk.customer.CustomerTestApi.id(sneaky);
            assertThat(customerDocument(sneakyId).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            mockMvc.perform(get("/api/v1/customers/{id}", sneakyId).header("Authorization", shopB.bearer()))
                    .andExpect(status().isNotFound());
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId()).doesNotContain("Beta Buyer");
        }

        private org.bson.Document customerDocument(String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, "customers");
        }
    }

    // ==== 11. Orders ====================================================================

    /**
     * Orders (docs/modules/ORDER.md §11). Every order endpoint takes an order id; a status change
     * on another shop's order would also move that shop's stock and customer counters, so those
     * are checked unchanged too. Referenced ids (customer, variant) of another shop are 404.
     */
    @Nested
    class Orders {

        private com.sellerdesk.order.OrderTestApi api;
        private ProductTestApi products;
        private String variantOfB;
        private String orderOfB;
        private String customerOfB;

        @BeforeEach
        void shopBHasAnOrder() throws Exception {
            api = new com.sellerdesk.order.OrderTestApi(mockMvc);
            products = new ProductTestApi(mockMvc);
            variantOfB = ProductTestApi.variantId(products.createOk(shopB.bearer(), "Beta Kurta", "B-KURTA-1"), 0);
            new com.sellerdesk.inventory.InventoryTestApi(mockMvc).restockOk(shopB.bearer(), variantOfB, 5);
            orderOfB = api.createOrder(shopB.bearer(), variantOfB, 1);
            customerOfB = document("orders", orderOfB).get("customerId").toString();
        }

        @Test
        void otherShopsOrderIsNotFoundOnEveryIdEndpointAndNothingMoves() throws Exception {
            // B's order is CONFIRMED so that every action would have a side effect if it got through.
            api.actionOk(shopB.bearer(), orderOfB, "confirm");
            org.bson.Document orderBefore = document("orders", orderOfB);
            org.bson.Document productBefore = productOf(variantOfB);
            org.bson.Document customerBefore = document("customers", customerOfB);
            long movementsBefore = mongoTemplate.count(new org.springframework.data.mongodb.core.query.Query(), "stock_movements");

            assertHiddenFromOtherShop("/api/v1/orders/" + orderOfB);
            assertHiddenFromOtherShop("/api/v1/orders/" + orderOfB + "/timeline");
            assertNotFoundForA(com.sellerdesk.order.OrderTestApi.updateRequest(orderOfB, 1,
                    List.of(com.sellerdesk.order.OrderTestApi.line(variantOfB, 1)), ""));
            for (String action : List.of("confirm", "pack", "ship", "deliver", "return", "cancel")) {
                assertNotFoundForA(com.sellerdesk.order.OrderTestApi.actionRequest(orderOfB, action));
            }

            assertThat(document("orders", orderOfB)).isEqualTo(orderBefore);
            assertThat(productOf(variantOfB)).isEqualTo(productBefore);
            assertThat(document("customers", customerOfB)).isEqualTo(customerBefore);
            assertThat(mongoTemplate.count(new org.springframework.data.mongodb.core.query.Query(), "stock_movements"))
                    .isEqualTo(movementsBefore);
        }

        @Test
        void listShowsOnlyOwnOrdersAlsoWhenSearchingForBsNumberOrPhone() throws Exception {
            String variantOfA = ProductTestApi.variantId(products.createOk(shopA.bearer(), "Alpha Kurta", "A-KURTA-1"), 0);
            String orderOfA = com.sellerdesk.order.OrderTestApi.id(api.createOk(shopA.bearer(),
                    com.sellerdesk.order.OrderTestApi.orderJson(java.util.UUID.randomUUID().toString(), "01912345678",
                            "INSIDE_DHAKA", List.of(com.sellerdesk.order.OrderTestApi.line(variantOfA, 1)), "")));

            String all = body(get("/api/v1/orders").header("Authorization", shopA.bearer()));
            assertThat(all).contains(orderOfA).doesNotContain(orderOfB).contains("\"totalElements\":1");
            // B's customer phone (OrderTestApi.PHONE) and every filter combination find nothing of B.
            for (String query : List.of("?q=" + com.sellerdesk.order.OrderTestApi.PHONE, "?status=PENDING",
                    "?source=MESSENGER", "?from=2020-01-01&to=2099-12-31")) {
                String found = body(get("/api/v1/orders" + query).header("Authorization", shopA.bearer()));
                assertThat(found).as(query).doesNotContain(orderOfB).doesNotContain(customerOfB);
            }
            // Both shops have an order #1: A's search for it finds only A's own.
            String byNumber = body(get("/api/v1/orders?q=SD-1").header("Authorization", shopA.bearer()));
            assertThat(byNumber).contains(orderOfA).doesNotContain(orderOfB).contains("\"totalElements\":1");
        }

        @Test
        void bulkWithBsOrderReportsNotFoundAndLeavesItAlone() throws Exception {
            org.bson.Document orderBefore = document("orders", orderOfB);
            org.bson.Document productBefore = productOf(variantOfB);

            mockMvc.perform(post("/api/v1/orders/bulk-status").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"action\":\"CONFIRM\",\"orderIds\":[\"%s\"]}".formatted(orderOfB)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.succeeded").value(0))
                    .andExpect(jsonPath("$.results[0].ok").value(false))
                    .andExpect(jsonPath("$.results[0].errorCode").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.results[0].orderNumber").doesNotExist());

            assertThat(document("orders", orderOfB)).isEqualTo(orderBefore);
            assertThat(productOf(variantOfB)).isEqualTo(productBefore);
        }

        @Test
        void customerAndVariantIdsOfShopBAreNotFoundAndTakeNoOrderNumber() throws Exception {
            String variantOfA = ProductTestApi.variantId(products.createOk(shopA.bearer(), "Alpha Kurta", "A-KURTA-1"), 0);

            assertNotFoundForA(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON)
                    .content(com.sellerdesk.order.OrderTestApi.orderJson(com.sellerdesk.order.OrderTestApi.line(variantOfB, 1))));
            assertNotFoundForA(post("/api/v1/orders").contentType(MediaType.APPLICATION_JSON).content("""
                    {"requestId":"%s","customerId":"%s","items":[%s],"source":"PHONE"}"""
                    .formatted(java.util.UUID.randomUUID(), customerOfB, com.sellerdesk.order.OrderTestApi.line(variantOfA, 1))));
            assertThat(document("shops", shopA.shopId()).get("orderSeq", Number.class).longValue()).isZero();
            assertThat(mongoTemplate.count(new org.springframework.data.mongodb.core.query.Query(
                    org.springframework.data.mongodb.core.query.Criteria.where("shopId")
                            .is(new org.bson.types.ObjectId(shopA.shopId()))), "orders")).isZero();

            // A PENDING edit of A's own order may not add B's variant either.
            String orderOfA = api.createOrder(shopA.bearer(), variantOfA, 1);
            assertNotFoundForA(com.sellerdesk.order.OrderTestApi.updateRequest(orderOfA, 0, List.of(
                    com.sellerdesk.order.OrderTestApi.line(variantOfA, 1), com.sellerdesk.order.OrderTestApi.line(variantOfB, 1)), ""));
            assertThat(document("orders", orderOfA).getList("items", org.bson.Document.class)).hasSize(1);
        }

        @Test
        void shopIdInBodyIsIgnoredAndNumbersAndRequestIdsArePerShop() throws Exception {
            String variantOfA = ProductTestApi.variantId(products.createOk(shopA.bearer(), "Alpha Kurta", "A-KURTA-1"), 0);
            String requestIdOfB = document("orders", orderOfB).getString("requestId");

            // Same requestId as B's order: no clash, A gets its own order #1.
            String json = com.sellerdesk.order.OrderTestApi.orderJson(requestIdOfB, "01712345678", "INSIDE_DHAKA",
                    List.of(com.sellerdesk.order.OrderTestApi.line(variantOfA, 1)), ",\"shopId\":\"" + shopB.shopId() + "\"");
            String created = api.create(shopA.bearer(), json)
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.orderNumber").value("SD-1"))
                    .andReturn().getResponse().getContentAsString();
            String orderOfA = com.sellerdesk.order.OrderTestApi.id(created);
            assertThat(orderOfA).isNotEqualTo(orderOfB);
            assertThat(document("orders", orderOfA).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            // A's customer with the same phone is A's own record, not B's.
            assertThat(document("orders", orderOfA).get("customerId").toString()).isNotEqualTo(customerOfB);
            mockMvc.perform(get("/api/v1/orders/{id}", orderOfA).header("Authorization", shopB.bearer()))
                    .andExpect(status().isNotFound());

            mockMvc.perform(com.sellerdesk.order.OrderTestApi.updateRequest(orderOfA, 0,
                            List.of(com.sellerdesk.order.OrderTestApi.line(variantOfA, 2)), ",\"shopId\":\"" + shopB.shopId() + "\"")
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk());
            assertThat(document("orders", orderOfA).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId()).doesNotContain("Beta Kurta").doesNotContain("B-KURTA-1");
        }

        private org.bson.Document document(String collection, String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, collection);
        }

        private org.bson.Document productOf(String variantId) {
            return mongoTemplate.findOne(new org.springframework.data.mongodb.core.query.Query(
                    org.springframework.data.mongodb.core.query.Criteria.where("variants.variantId")
                            .is(new org.bson.types.ObjectId(variantId))), org.bson.Document.class, "products");
        }
    }

    // ==== 12. Shipments (courier) ======================================================

    /**
     * Shipments (docs/modules/COURIER.md §9). Every {@code {id}} endpoint with B's shipment or B's
     * order → 404 and nothing moves at the courier or in B's data. Lists show only own shipments.
     * The webhook takes the shop from the shipment, never from the body.
     */
    @Nested
    class Shipments {

        private com.sellerdesk.courier.CourierTestApi api;
        private com.sellerdesk.courier.provider.mock.MockCourierProvider mockCourier;
        private String orderOfB;
        private String shipmentOfB;
        private String consignmentOfB;

        @BeforeEach
        void shopBHasABookedOrder() throws Exception {
            mockCourier = applicationContext.getBean(com.sellerdesk.courier.provider.mock.MockCourierProvider.class);
            mockCourier.reset();
            api = new com.sellerdesk.courier.CourierTestApi(mockMvc);
            orderOfB = api.packedOrder(shopB.bearer(), "B-SHIP-1")[1];
            String shipment = api.sendOk(shopB.bearer(), orderOfB);
            shipmentOfB = com.sellerdesk.courier.CourierTestApi.id(shipment);
            consignmentOfB = com.sellerdesk.courier.CourierTestApi.consignmentId(shipment);
        }

        @Test
        void otherShopsShipmentAndOrderAreNotFoundOnEveryIdEndpointAndNothingMoves() throws Exception {
            org.bson.Document shipmentBefore = document("shipments", shipmentOfB);
            org.bson.Document orderBefore = document("orders", orderOfB);
            String parcelStatusBefore = mockCourier.parcel(consignmentOfB).orElseThrow().status();

            assertHiddenFromOtherShop("/api/v1/shipments/" + shipmentOfB);
            assertHiddenFromOtherShop("/api/v1/orders/" + orderOfB + "/shipments");
            assertNotFoundForA(post("/api/v1/shipments/{id}/track", shipmentOfB));
            assertNotFoundForA(com.sellerdesk.courier.CourierTestApi.cancelRequest(shipmentOfB));
            assertNotFoundForA(com.sellerdesk.courier.CourierTestApi.sendRequest(orderOfB, "MOCK"));

            assertThat(document("shipments", shipmentOfB)).isEqualTo(shipmentBefore);
            assertThat(document("orders", orderOfB)).isEqualTo(orderBefore);
            assertThat(mockCourier.parcel(consignmentOfB).orElseThrow().status()).isEqualTo(parcelStatusBefore);
            assertThat(mockCourier.parcels()).hasSize(1);
        }

        @Test
        void listsShowOnlyOwnShipments() throws Exception {
            String orderOfA = api.packedOrder(shopA.bearer(), "A-SHIP-1")[1];
            String shipmentOfA = com.sellerdesk.courier.CourierTestApi.id(api.sendOk(shopA.bearer(), orderOfA));

            for (String query : List.of("", "?status=CREATED", "?provider=MOCK")) {
                String found = body(get("/api/v1/shipments" + query).header("Authorization", shopA.bearer()));
                assertThat(found).as(query).contains(shipmentOfA).doesNotContain(shipmentOfB).doesNotContain(orderOfB)
                        .contains("\"totalElements\":1");
            }
        }

        @Test
        void bulkWithBsOrderReportsNotFoundAndBooksNothing() throws Exception {
            mockMvc.perform(post("/api/v1/shipments/bulk").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"provider\":\"MOCK\",\"orderIds\":[\"%s\"]}".formatted(orderOfB)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.succeeded").value(0))
                    .andExpect(jsonPath("$.results[0].errorCode").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.results[0].orderNumber").doesNotExist());
            assertThat(mongoTemplate.count(new Query(), "shipments")).isOne();
        }

        @Test
        void shopIdInTheBodyIsIgnoredAndBothShopsCanBookTheirOrderNumberOne() throws Exception {
            String orderOfA = api.packedOrder(shopA.bearer(), "A-SHIP-1")[1];
            String created = mockMvc.perform(post("/api/v1/orders/{id}/shipment", orderOfA).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"provider\":\"MOCK\",\"shopId\":\"%s\"}".formatted(shopB.shopId())))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.orderNumber").value("SD-1"))
                    .andReturn().getResponse().getContentAsString();
            String shipmentOfA = com.sellerdesk.courier.CourierTestApi.id(created);

            org.bson.Document saved = document("shipments", shipmentOfA);
            assertThat(saved.get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            assertThat(saved.getString("merchantRef")).isNotEqualTo(document("shipments", shipmentOfB).getString("merchantRef"));
            assertThat(document("shipments", shipmentOfB).getString("orderNumber")).isEqualTo("SD-1");
            mockMvc.perform(get("/api/v1/shipments/{id}", shipmentOfA).header("Authorization", shopB.bearer()))
                    .andExpect(status().isNotFound());
        }

        @Test
        void webhookTakesTheShopFromTheShipmentNeverFromTheBody() throws Exception {
            String orderOfA = api.packedOrder(shopA.bearer(), "A-SHIP-1")[1];
            String shipmentOfA = com.sellerdesk.courier.CourierTestApi.id(api.sendOk(shopA.bearer(), orderOfA));
            org.bson.Document orderOfABefore = document("orders", orderOfA);
            org.bson.Document shipmentOfABefore = document("shipments", shipmentOfA);

            // B's consignment, but the body names A's shop, A's order and A's shipment.
            api.webhook(com.sellerdesk.courier.CourierTestApi.webhookJson("ev-cross", consignmentOfB, "picked_up",
                            ",\"shopId\":\"%s\",\"orderId\":\"%s\",\"shipmentId\":\"%s\"".formatted(
                                    shopA.shopId(), orderOfA, shipmentOfA)))
                    .andExpect(status().isOk());

            assertThat(document("orders", orderOfB).getString("status")).isEqualTo("SHIPPED");
            assertThat(document("shipments", shipmentOfB).getString("status")).isEqualTo("PICKED_UP");
            assertThat(document("orders", orderOfA)).isEqualTo(orderOfABefore);
            assertThat(document("shipments", shipmentOfA)).isEqualTo(shipmentOfABefore);
            // The stock movement was written in B's shop.
            org.bson.Document deduct = mongoTemplate.findOne(new Query(Criteria.where("type").is("DEDUCT")),
                    org.bson.Document.class, "stock_movements");
            assertThat(deduct.get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopB.shopId()));
            assertThat(TenantContext.getShopId()).isNull();
        }

        @Test
        void aShopsOrderIsNotBlockedByAnotherShopsActiveShipment() throws Exception {
            // B's active shipment must not make A's manual ship / cancel look "booked".
            String[] a = api.packedOrder(shopA.bearer(), "A-SHIP-1");
            new com.sellerdesk.order.OrderTestApi(mockMvc).actionOk(shopA.bearer(), a[1], "ship");
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId()).doesNotContain(consignmentOfB);
        }

        private org.bson.Document document(String collection, String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, collection);
        }
    }

    @Nested
    class Returns {

        private com.sellerdesk.returns.ReturnTestApi api;
        private String variantOfB;
        private String orderOfB;
        private String returnOfB;

        @BeforeEach
        void shopBHasADeliveredOrderWithAReturn() throws Exception {
            api = new com.sellerdesk.returns.ReturnTestApi(mockMvc);
            variantOfB = api.variantWithStock(shopB.bearer(), "B-RET-1", 10);
            orderOfB = api.orderIn(shopB.bearer(), "DELIVERED", com.sellerdesk.returns.ReturnTestApi.line(variantOfB, 3));
            returnOfB = api.createOk(shopB.bearer(), orderOfB, com.sellerdesk.returns.ReturnTestApi.line(variantOfB, 1));
        }

        @Test
        void otherShopsReturnAndOrderAreNotFoundOnEveryIdEndpointAndNothingChanges() throws Exception {
            org.bson.Document returnBefore = document("returns", returnOfB);
            org.bson.Document orderBefore = document("orders", orderOfB);
            org.bson.Document productBefore = mongoTemplate.findOne(new Query(), org.bson.Document.class, "products");

            assertHiddenFromOtherShop("/api/v1/returns/" + returnOfB);
            assertHiddenFromOtherShop("/api/v1/orders/" + orderOfB + "/returns");
            String condition = com.sellerdesk.returns.ReturnTestApi.condition(variantOfB, 1, 0);
            assertNotFoundForA(com.sellerdesk.returns.ReturnTestApi.receiveRequest(returnOfB, condition));
            assertNotFoundForA(com.sellerdesk.returns.ReturnTestApi.closeRequest(returnOfB, "{\"returnShippingLoss\":0}"));
            assertNotFoundForA(patch("/api/v1/returns/{id}", returnOfB).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"notes\":\"mine now\",\"version\":0}"));
            assertNotFoundForA(com.sellerdesk.returns.ReturnTestApi.createRequest(orderOfB,
                    com.sellerdesk.returns.ReturnTestApi.line(variantOfB, 1)));

            assertThat(document("returns", returnOfB)).isEqualTo(returnBefore);
            assertThat(document("orders", orderOfB)).isEqualTo(orderBefore);
            assertThat(mongoTemplate.findOne(new Query(), org.bson.Document.class, "products")).isEqualTo(productBefore);
            assertThat(mongoTemplate.count(new Query(Criteria.where("type").is("RETURN")), "stock_movements")).isZero();
            assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
        }

        @Test
        void listsShowOnlyOwnReturnsAlsoWhenSearchingForTheOtherShopsNumberOrPhone() throws Exception {
            String variantOfA = api.variantWithStock(shopA.bearer(), "A-RET-1", 10);
            String orderOfA = api.orderIn(shopA.bearer(), "DELIVERED", com.sellerdesk.returns.ReturnTestApi.line(variantOfA, 1));
            String returnOfA = api.createOk(shopA.bearer(), orderOfA, com.sellerdesk.returns.ReturnTestApi.line(variantOfA, 1));

            // Both shops have order SD-1 and the same customer phone.
            for (String query : List.of("", "?status=EXPECTED", "?q=SD-1", "?q=" + com.sellerdesk.order.OrderTestApi.PHONE,
                    "?reason=WRONG_ITEM")) {
                String found = body(get("/api/v1/returns" + query).header("Authorization", shopA.bearer()));
                assertThat(found).as(query).contains(returnOfA).doesNotContain(returnOfB).doesNotContain(orderOfB)
                        .contains("\"totalElements\":1");
            }
        }

        @Test
        void otherShopsVariantOnOwnOrderIsNotFound() throws Exception {
            String variantOfA = api.variantWithStock(shopA.bearer(), "A-RET-2", 10);
            String orderOfA = api.orderIn(shopA.bearer(), "DELIVERED", com.sellerdesk.returns.ReturnTestApi.line(variantOfA, 1));
            assertNotFoundForA(com.sellerdesk.returns.ReturnTestApi.createRequest(orderOfA,
                    com.sellerdesk.returns.ReturnTestApi.line(variantOfB, 1)));
            assertThat(mongoTemplate.count(new Query(), "returns")).isOne();
        }

        @Test
        void shopIdInTheBodyIsIgnoredAndTheOtherShopsRequestIdDoesNotBlockA() throws Exception {
            String bRequestId = document("returns", returnOfB).getString("requestId");
            String variantOfA = api.variantWithStock(shopA.bearer(), "A-RET-3", 10);
            String orderOfA = api.orderIn(shopA.bearer(), "DELIVERED", com.sellerdesk.returns.ReturnTestApi.line(variantOfA, 2));
            String json = com.sellerdesk.returns.ReturnTestApi.createJson(bRequestId, "WRONG_ITEM",
                    ",\"shopId\":\"%s\"".formatted(shopB.shopId()), com.sellerdesk.returns.ReturnTestApi.line(variantOfA, 1));

            String created = mockMvc.perform(com.sellerdesk.returns.ReturnTestApi.createRawRequest(orderOfA, json)
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String returnOfA = com.sellerdesk.returns.ReturnTestApi.id(created);
            assertThat(returnOfA).isNotEqualTo(returnOfB);
            assertThat(document("returns", returnOfA).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));

            // shopId in a receive body is ignored too.
            mockMvc.perform(post("/api/v1/returns/{id}/receive", returnOfA).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"shopId\":\"%s\",\"items\":[%s]}".formatted(shopB.shopId(),
                                    com.sellerdesk.returns.ReturnTestApi.condition(variantOfA, 1, 0))))
                    .andExpect(status().isOk());
            assertThat(document("returns", returnOfB).getString("status")).isEqualTo("EXPECTED");
            org.bson.Document movement = mongoTemplate.findOne(new Query(Criteria.where("type").is("RETURN")),
                    org.bson.Document.class, "stock_movements");
            assertThat(movement.get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
        }

        @Test
        void courierReturnedForTheOtherShopsShipmentCreatesTheReturnOnlyThere() throws Exception {
            var mockCourier = applicationContext.getBean(com.sellerdesk.courier.provider.mock.MockCourierProvider.class);
            mockCourier.reset();
            var courier = new com.sellerdesk.courier.CourierTestApi(mockMvc);
            String shippedOfB = courier.packedOrder(shopB.bearer(), "B-RET-C")[1];
            String consignment = com.sellerdesk.courier.CourierTestApi.consignmentId(courier.sendOk(shopB.bearer(), shippedOfB));
            courier.webhook(consignment, "picked_up").andExpect(status().isOk());
            String orderOfA = api.orderIn(shopA.bearer(), "SHIPPED",
                    com.sellerdesk.returns.ReturnTestApi.line(api.variantWithStock(shopA.bearer(), "A-RET-C", 5), 1));
            org.bson.Document orderOfABefore = document("orders", orderOfA);

            // B's consignment, but the body names A's shop and A's order.
            courier.webhook(com.sellerdesk.courier.CourierTestApi.webhookJson("ev-ret-cross", consignment, "returned",
                            ",\"shopId\":\"%s\",\"orderId\":\"%s\"".formatted(shopA.shopId(), orderOfA)))
                    .andExpect(status().isOk());

            org.bson.Document created = mongoTemplate.findOne(new Query(Criteria.where("orderId")
                    .is(new org.bson.types.ObjectId(shippedOfB))), org.bson.Document.class, "returns");
            assertThat(created.get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopB.shopId()));
            assertThat(document("orders", shippedOfB).getString("status")).isEqualTo("RETURNED");
            assertThat(document("orders", orderOfA)).isEqualTo(orderOfABefore);
            assertThat(mongoTemplate.count(new Query(Criteria.where("shopId")
                    .is(new org.bson.types.ObjectId(shopA.shopId()))), "returns")).isZero();
            assertThat(TenantContext.getShopId()).isNull();
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId());
        }

        private org.bson.Document document(String collection, String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, collection);
        }
    }

    @Nested
    class CodSettlements {

        private com.sellerdesk.cod.CodTestApi api;
        private com.sellerdesk.cod.CodTestApi.Parcel parcelOfB;
        private String settlementOfB;

        @BeforeEach
        void shopBHasASettlement() throws Exception {
            applicationContext.getBean(com.sellerdesk.courier.provider.mock.MockCourierProvider.class).reset();
            api = new com.sellerdesk.cod.CodTestApi(mockMvc);
            parcelOfB = api.delivered(shopB.bearer(), "B-COD-1");
            settlementOfB = com.sellerdesk.cod.CodTestApi.id(api.createOk(shopB.bearer(), parcelOfB.shipmentId()));
        }

        @Test
        void otherShopsSettlementIsNotFoundOnEveryIdEndpointAndNothingChanges() throws Exception {
            org.bson.Document before = document("cod_settlements", settlementOfB);
            org.bson.Document shipmentBefore = document("shipments", parcelOfB.shipmentId());

            assertHiddenFromOtherShop("/api/v1/cod/settlements/" + settlementOfB);
            assertNotFoundForA(com.sellerdesk.cod.CodTestApi.paymentRequest(settlementOfB, java.util.UUID.randomUUID().toString(), 100));
            assertNotFoundForA(com.sellerdesk.cod.CodTestApi.reasonRequest(settlementOfB, "dispute", "mine"));
            assertNotFoundForA(post("/api/v1/cod/settlements/{id}/resolve", settlementOfB));
            assertNotFoundForA(com.sellerdesk.cod.CodTestApi.reasonRequest(settlementOfB, "void", "mine"));
            assertNotFoundForA(patch("/api/v1/cod/shipments/{id}/fees", parcelOfB.shipmentId())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"codFee\":0}"));

            assertThat(document("cod_settlements", settlementOfB)).isEqualTo(before);
            assertThat(document("shipments", parcelOfB.shipmentId())).isEqualTo(shipmentBefore);
        }

        @Test
        void aSettlementWithTheOtherShopsShipmentIs404AndClaimsNothing() throws Exception {
            // Free B's shipment again, so it would be OPEN if A could see it.
            mockMvc.perform(com.sellerdesk.cod.CodTestApi.reasonRequest(settlementOfB, "void", "redo")
                    .header("Authorization", shopB.bearer())).andExpect(status().isOk());
            org.bson.Document shipmentOfB = document("shipments", parcelOfB.shipmentId());
            com.sellerdesk.cod.CodTestApi.Parcel parcelOfA = api.delivered(shopA.bearer(), "A-COD-1");

            for (List<String> ids : List.of(List.of(parcelOfB.shipmentId()), List.of(parcelOfA.shipmentId(), parcelOfB.shipmentId()))) {
                assertNotFoundForA(com.sellerdesk.cod.CodTestApi.createRequest(java.util.UUID.randomUUID().toString(), ids, ""));
            }
            assertThat(document("shipments", parcelOfB.shipmentId())).isEqualTo(shipmentOfB);
            assertThat(document("shipments", parcelOfA.shipmentId()).getString("settlementState")).isEqualTo("OPEN");
            assertThat(mongoTemplate.count(new Query(Criteria.where("shopId")
                    .is(new org.bson.types.ObjectId(shopA.shopId()))), "cod_settlements")).isZero();
        }

        @Test
        void listsAndSummaryShowOnlyOwnData() throws Exception {
            com.sellerdesk.cod.CodTestApi.Parcel settledOfA = api.delivered(shopA.bearer(), "A-COD-2");
            com.sellerdesk.cod.CodTestApi.Parcel openOfA = api.delivered(shopA.bearer(), "A-COD-3");
            String settlementOfA = com.sellerdesk.cod.CodTestApi.id(api.createOk(shopA.bearer(), settledOfA.shipmentId()));
            api.delivered(shopB.bearer(), "B-COD-2"); // an OPEN shipment of B

            String unsettled = body(get("/api/v1/cod/shipments/unsettled").header("Authorization", shopA.bearer()));
            assertThat(unsettled).contains(openOfA.shipmentId()).doesNotContain(parcelOfB.shipmentId()).contains("\"totalElements\":1");
            String settlements = body(get("/api/v1/cod/settlements").header("Authorization", shopA.bearer()));
            assertThat(settlements).contains(settlementOfA).doesNotContain(settlementOfB).contains("\"totalElements\":1");
            assertThat(body(get("/api/v1/cod/shipments/missing-fees").header("Authorization", shopA.bearer())))
                    .contains("\"totalElements\":0");

            String summary = body(get("/api/v1/cod/summary").header("Authorization", shopA.bearer()));
            assertThat(summary).contains("\"unsettledCount\":1").contains("\"openSettlementCount\":1")
                    .contains("\"unsettledExpected\":" + openOfA.expectedPayout());
        }

        @Test
        void shopIdInTheBodyIsIgnoredAndBothShopsHaveSettlementOne() throws Exception {
            com.sellerdesk.cod.CodTestApi.Parcel parcelOfA = api.delivered(shopA.bearer(), "A-COD-4");
            String bRequestId = document("cod_settlements", settlementOfB).getString("requestId");
            String created = mockMvc.perform(com.sellerdesk.cod.CodTestApi.createRequest(bRequestId,
                            List.of(parcelOfA.shipmentId()), ",\"shopId\":\"%s\"".formatted(shopB.shopId()))
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.number").value("STL-1"))
                    .andReturn().getResponse().getContentAsString();
            String settlementOfA = com.sellerdesk.cod.CodTestApi.id(created);
            assertThat(document("cod_settlements", settlementOfA).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            assertThat(document("cod_settlements", settlementOfB).getLong("number")).isEqualTo(1L);

            mockMvc.perform(post("/api/v1/cod/settlements/{id}/payments", settlementOfA).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestId\":\"%s\",\"amount\":100,\"receivedAt\":\"2026-11-28T10:00:00Z\",\"method\":\"CASH\",\"shopId\":\"%s\"}"
                                    .formatted(java.util.UUID.randomUUID(), shopB.shopId())))
                    .andExpect(status().isOk());
            assertThat(document("cod_settlements", settlementOfB).getLong("receivedAmount")).isZero();
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId());
        }

        private org.bson.Document document(String collection, String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, collection);
        }
    }

    @Nested
    class Notifications {

        private com.sellerdesk.notification.service.NotificationService service;
        private String notificationOfB;

        @BeforeEach
        void shopBHasANotification() {
            service = applicationContext.getBean(com.sellerdesk.notification.service.NotificationService.class);
            notificationOfB = create(shopB.shopId(), "LOW_STOCK:b:none");
        }

        private String create(String shopId, String key) {
            return com.sellerdesk.common.security.SystemActorScope.runAs(shopId, com.sellerdesk.common.security.SystemActor.system(),
                    () -> service.create(new com.sellerdesk.notification.service.NewNotification(
                            com.sellerdesk.notification.model.NotificationType.LOW_STOCK, "Low stock: " + key, "message",
                            new com.sellerdesk.notification.model.NotificationLink(
                                    com.sellerdesk.notification.model.NotificationLink.Kind.INVENTORY, null), key))).orElseThrow().getId();
        }

        @Test
        void otherShopsNotificationCannotBeMarkedReadAndStaysUnread() throws Exception {
            mockMvc.perform(post("/api/v1/notifications/{id}/read", notificationOfB).header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"));
            org.bson.Document b = mongoTemplate.findById(new org.bson.types.ObjectId(notificationOfB), org.bson.Document.class,
                    "notifications");
            assertThat(b.getList("readBy", Object.class)).isEmpty();
        }

        @Test
        void listsCountsAndReadAllAreOwnShopOnly() throws Exception {
            String notificationOfA = create(shopA.shopId(), "LOW_STOCK:a:none");

            String list = body(get("/api/v1/notifications").header("Authorization", shopA.bearer()));
            assertThat(list).contains(notificationOfA).doesNotContain(notificationOfB).contains("\"totalElements\":1");
            assertThat(body(get("/api/v1/notifications/unread-count").header("Authorization", shopA.bearer())))
                    .isEqualTo("{\"count\":1}");

            mockMvc.perform(post("/api/v1/notifications/read-all").header("Authorization", shopA.bearer()))
                    .andExpect(jsonPath("$.updated").value(1));
            assertThat(body(get("/api/v1/notifications/unread-count").header("Authorization", shopB.bearer())))
                    .isEqualTo("{\"count\":1}");
        }

        @Test
        void jobsWriteEachShopsNotificationsWithItsOwnShopAndLeaveNoContext() throws Exception {
            com.sellerdesk.notification.service.NotificationJobs jobs =
                    applicationContext.getBean(com.sellerdesk.notification.service.NotificationJobs.class);
            java.time.LocalDate day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")).minusDays(1);

            com.sellerdesk.notification.service.NotificationJobs.RunResult result = jobs.dailySummary(day);

            assertThat(result.shops()).isEqualTo(2);
            assertThat(result.created()).isEqualTo(2);
            for (TestOwner owner : List.of(shopA, shopB)) {
                assertThat(mongoTemplate.count(new Query(Criteria.where("type").is("DAILY_SUMMARY")
                        .and("shopId").is(new org.bson.types.ObjectId(owner.shopId()))), "notifications")).isOne();
                assertThat(body(get("/api/v1/notifications?unread=true").header("Authorization", owner.bearer())))
                        .contains("\"totalElements\":" + (owner == shopB ? 2 : 1));
            }
            assertThat(TenantContext.getShopId()).isNull();
        }
    }

    @Nested
    class Analytics {

        private static final String OCT = "from=2026-10-01&to=2026-10-31";

        @BeforeEach
        void bothShopsHaveDataOnTheSameDays() {
            new com.sellerdesk.analytics.AnalyticsSeed(mongoTemplate, shopA.shopId(), 1).seed();
            // B: the same orders on the same days, every amount ten times bigger.
            new com.sellerdesk.analytics.AnalyticsSeed(mongoTemplate, shopB.shopId(), 10).seed();
        }

        private long number(TestOwner owner, String path, String jsonPath) throws Exception {
            return ((Number) com.jayway.jsonpath.JsonPath.read(
                    body(get("/api/v1/analytics/" + path).header("Authorization", owner.bearer())), jsonPath)).longValue();
        }

        @Test
        void eachShopSeesExactlyItsOwnNumbersOnEveryEndpoint() throws Exception {
            // A first, then B with the same range: B must not get A's cached answer (and the other way round).
            assertThat(number(shopA, "sales?" + OCT, "$.totals.sales")).isEqualTo(560_000);
            assertThat(number(shopB, "sales?" + OCT, "$.totals.sales")).isEqualTo(5_600_000);
            assertThat(number(shopA, "sales?" + OCT, "$.totals.sales")).isEqualTo(560_000);

            assertThat(number(shopA, "sales?" + OCT, "$.totals.orders")).isEqualTo(6);
            assertThat(number(shopA, "top-products?" + OCT + "&level=variant", "$.rows[0].revenue")).isEqualTo(225_000);
            assertThat(number(shopB, "top-products?" + OCT + "&level=variant", "$.rows[0].revenue")).isEqualTo(2_250_000);
            assertThat(number(shopA, "funnel?" + OCT, "$.created")).isEqualTo(6);
            assertThat(number(shopA, "sources?" + OCT, "$.rows[0].sales")).isEqualTo(300_000);
            assertThat(number(shopA, "returns?" + OCT, "$.totalLoss")).isEqualTo(12_000);
            assertThat(number(shopB, "returns?" + OCT, "$.totalLoss")).isEqualTo(120_000);
            assertThat(number(shopA, "couriers?" + OCT, "$.rows[0].collected")).isEqualTo(155_000);
            assertThat(number(shopA, "overview?" + OCT, "$.deliveredRevenue")).isEqualTo(160_000);
            assertThat(number(shopB, "overview?" + OCT, "$.deliveredRevenue")).isEqualTo(1_600_000);
        }

        @Test
        void aShopIdInTheQueryIsIgnored() throws Exception {
            String json = body(get("/api/v1/analytics/sales?" + OCT + "&shopId=" + shopB.shopId())
                    .header("Authorization", shopA.bearer()));
            assertThat(((Number) com.jayway.jsonpath.JsonPath.read(json, "$.totals.sales")).longValue()).isEqualTo(560_000);
            assertThat(json).doesNotContain(shopB.shopId());
        }
    }

    @Nested
    class Invoices {

        private String orderOfA;
        private String orderOfB;

        @BeforeEach
        void bothShopsHaveAnOrder() throws Exception {
            com.sellerdesk.order.OrderTestApi orders = new com.sellerdesk.order.OrderTestApi(mockMvc);
            ProductTestApi products = new ProductTestApi(mockMvc);
            com.sellerdesk.inventory.InventoryTestApi inventory = new com.sellerdesk.inventory.InventoryTestApi(mockMvc);
            String variantOfA = ProductTestApi.variantId(products.createOk(shopA.bearer(), "Alpha Saree", "A-SAREE-1"), 0);
            String variantOfB = ProductTestApi.variantId(products.createOk(shopB.bearer(), "Beta Kurta", "B-KURTA-1"), 0);
            inventory.restockOk(shopA.bearer(), variantOfA, 5);
            inventory.restockOk(shopB.bearer(), variantOfB, 5);
            orderOfA = orders.createOrder(shopA.bearer(), variantOfA, 1);
            orderOfB = orders.createOrder(shopB.bearer(), variantOfB, 1);
        }

        @Test
        void anotherShopsOrderIsNotFoundForEveryDocument() throws Exception {
            assertHiddenFromOtherShop("/api/v1/orders/" + orderOfB + "/invoice");
            assertHiddenFromOtherShop("/api/v1/orders/" + orderOfB + "/packing-slip");
        }

        @Test
        void bulkWithAnotherShopsOrderIs404AndPrintsNothing() throws Exception {
            String body = mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"type\":\"INVOICE\",\"orderIds\":[\"%s\",\"%s\"]}".formatted(orderOfA, orderOfB)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("orderIds[1]"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(body).doesNotContain(shopB.shopId()).doesNotContain("Beta Kurta").doesNotContain("%PDF");
        }

        @Test
        void ownPdfContainsNothingOfTheOtherShopAndAShopIdInTheBodyIsIgnored() throws Exception {
            byte[] pdf = mockMvc.perform(post("/api/v1/orders/documents").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"type\":\"INVOICE\",\"orderIds\":[\"%s\"],\"shopId\":\"%s\"}".formatted(orderOfA, shopB.shopId())))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsByteArray();
            String text = com.sellerdesk.invoice.service.PdfTestSupport.text(pdf);
            assertThat(text).contains(shopA.shopName(), "Alpha Saree")
                    .doesNotContain(shopB.shopName()).doesNotContain("Beta Kurta");
        }
    }

    @Nested
    class Expenses {

        private String expenseOfB;

        private String createExpense(TestOwner owner, String requestId, String extra) throws Exception {
            String body = mockMvc.perform(post("/api/v1/expenses").header("Authorization", owner.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(("{\"requestId\":\"%s\",\"category\":\"RENT\",\"amount\":20000,"
                                    + "\"expenseDate\":\"2026-11-30\"%s}").formatted(requestId, extra)))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            return com.jayway.jsonpath.JsonPath.read(body, "$.id");
        }

        @BeforeEach
        void shopBHasAnExpense() throws Exception {
            expenseOfB = createExpense(shopB, java.util.UUID.randomUUID().toString(), "");
        }

        @Test
        void anotherShopsExpenseIsNotFoundOnEveryIdEndpointAndNothingChanges() throws Exception {
            org.bson.Document before = document(expenseOfB);
            assertHiddenFromOtherShop("/api/v1/expenses/" + expenseOfB);
            assertNotFoundForA(patch("/api/v1/expenses/{id}", expenseOfB).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"amount\":1,\"version\":0}"));
            assertNotFoundForA(post("/api/v1/expenses/{id}/archive", expenseOfB));
            assertThat(document(expenseOfB)).isEqualTo(before);
        }

        @Test
        void listsShowOnlyOwnExpenses() throws Exception {
            String expenseOfA = createExpense(shopA, java.util.UUID.randomUUID().toString(), "");
            for (String query : List.of("", "?archived=all", "?category=RENT", "?from=2026-11-01&to=2026-11-30")) {
                String found = body(get("/api/v1/expenses" + query).header("Authorization", shopA.bearer()));
                assertThat(found).as(query).contains(expenseOfA).doesNotContain(expenseOfB)
                        .contains("\"totalElements\":1").contains("\"totalAmount\":20000");
            }
        }

        @Test
        void shopIdInTheBodyIsIgnoredAndTheOtherShopsRequestIdDoesNotBlockA() throws Exception {
            String bRequestId = document(expenseOfB).getString("requestId");
            String expenseOfA = createExpense(shopA, bRequestId, ",\"shopId\":\"%s\"".formatted(shopB.shopId()));
            assertThat(expenseOfA).isNotEqualTo(expenseOfB);
            assertThat(document(expenseOfA).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopA.shopId()));
            assertThat(document(expenseOfB).get("shopId")).isEqualTo(new org.bson.types.ObjectId(shopB.shopId()));
        }

        private void assertNotFoundForA(MockHttpServletRequestBuilder request) throws Exception {
            String responseBody = mockMvc.perform(request.header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(responseBody).doesNotContain(shopB.shopId());
        }

        private org.bson.Document document(String id) {
            return mongoTemplate.findById(new org.bson.types.ObjectId(id), org.bson.Document.class, "expenses");
        }
    }

    @Nested
    class Profit {

        private static final String NOV = "from=2026-11-01&to=2026-11-30";

        @BeforeEach
        void bothShopsHaveTheWorkedExample() {
            new com.sellerdesk.profit.ProfitSeed(mongoTemplate, shopA.shopId(), 1).seed();
            // B: the same orders, returns and expenses on the same days, every amount ten times bigger.
            new com.sellerdesk.profit.ProfitSeed(mongoTemplate, shopB.shopId(), 10).seed();
        }

        private long number(TestOwner owner, String path, String jsonPath) throws Exception {
            return ((Number) com.jayway.jsonpath.JsonPath.read(
                    body(get("/api/v1/profit/" + path).header("Authorization", owner.bearer())), jsonPath)).longValue();
        }

        @Test
        void eachShopSeesExactlyItsOwnNumbersOnEveryEndpoint() throws Exception {
            // A first, then B with the same range: B must not get A's cached answer (and the other way round).
            assertThat(number(shopA, "summary?" + NOV, "$.netProfit")).isEqualTo(24_570);
            assertThat(number(shopB, "summary?" + NOV, "$.netProfit")).isEqualTo(245_700);
            assertThat(number(shopA, "summary?" + NOV, "$.netProfit")).isEqualTo(24_570);

            assertThat(number(shopA, "summary?" + NOV, "$.revenue")).isEqualTo(343_000);
            assertThat(number(shopA, "summary?" + NOV, "$.includedOrders")).isEqualTo(3);
            assertThat(number(shopA, "summary?" + NOV, "$.pendingReturns")).isEqualTo(1);
            assertThat(number(shopA, "products?" + NOV, "$.rows[0].revenue")).isEqualTo(300_000);
            assertThat(number(shopB, "products?" + NOV, "$.rows[0].revenue")).isEqualTo(3_000_000);
            assertThat(number(shopA, "expenses-by-category?" + NOV, "$.total")).isEqualTo(55_000);
            assertThat(number(shopB, "expenses-by-category?" + NOV, "$.total")).isEqualTo(550_000);
            assertThat(number(shopA, "excluded-orders?" + NOV, "$.totalElements")).isEqualTo(2);
            assertThat(number(shopA, "excluded-orders?" + NOV, "$.content[0].total")).isEqualTo(56_000);
        }

        @Test
        void anExpenseWriteInAOnlyRefreshesA() throws Exception {
            assertThat(number(shopA, "summary?" + NOV, "$.expenses")).isEqualTo(55_000);
            assertThat(number(shopB, "summary?" + NOV, "$.expenses")).isEqualTo(550_000);
            // Changed behind the API's back in B: B keeps its cached number (time-only for B)...
            mongoTemplate.getCollection("expenses").updateMany(
                    new org.bson.Document("shopId", new org.bson.types.ObjectId(shopB.shopId())).append("category", "ADS"),
                    new org.bson.Document("$set", new org.bson.Document("amount", 0L)));
            // ...even after A records an expense, which refreshes A at once.
            mockMvc.perform(post("/api/v1/expenses").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestId\":\"%s\",\"category\":\"ADS\",\"amount\":1000,\"expenseDate\":\"2026-11-02\"}"
                                    .formatted(java.util.UUID.randomUUID())))
                    .andExpect(status().isCreated());
            assertThat(number(shopA, "summary?" + NOV, "$.expenses")).isEqualTo(56_000);
            assertThat(number(shopB, "summary?" + NOV, "$.expenses")).isEqualTo(550_000);
        }

        @Test
        void aShopIdInTheQueryIsIgnored() throws Exception {
            String json = body(get("/api/v1/profit/summary?" + NOV + "&shopId=" + shopB.shopId())
                    .header("Authorization", shopA.bearer()));
            assertThat(((Number) com.jayway.jsonpath.JsonPath.read(json, "$.netProfit")).longValue()).isEqualTo(24_570);
            assertThat(json).doesNotContain(shopB.shopId());
        }
    }

    @Nested
    class AuditLogs {

        @Test
        void shopBEntriesAndPlatformEntriesAreNeverVisibleToShopA() throws Exception {
            String expenseJson = mockMvc.perform(post("/api/v1/expenses").header("Authorization", shopB.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestId\":\"%s\",\"category\":\"ADS\",\"amount\":2000,\"expenseDate\":\"2026-12-01\"}"
                                    .formatted(java.util.UUID.randomUUID())))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String bExpense = com.jayway.jsonpath.JsonPath.read(expenseJson, "$.id");

            // Also insert a PLATFORM-scoped entry targeting shopA directly.
            Instant now = Instant.now();
            mongoTemplate.getCollection("audit_logs").insertOne(new org.bson.Document()
                    .append("shopId", new org.bson.types.ObjectId(shopA.shopId()))
                    .append("scope", "PLATFORM")
                    .append("action", "PLATFORM_SHOP_SUSPENDED")
                    .append("targetType", "SHOP")
                    .append("targetId", shopA.shopId())
                    .append("actorId", new org.bson.types.ObjectId())
                    .append("actorName", "Platform Admin")
                    .append("actorRole", "PLATFORM_ADMIN")
                    .append("createdAt", java.util.Date.from(now))
                    .append("expiresAt", java.util.Date.from(now.plus(Duration.ofDays(365)))));

            // Wait briefly for shopB's async EXPENSE_CREATED audit write to land.
            long deadline = System.currentTimeMillis() + 5_000;
            while (mongoTemplate.count(new Query(Criteria.where("shopId")
                    .is(new org.bson.types.ObjectId(shopB.shopId()))), "audit_logs") == 0
                    && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
            }

            // Shop A sees neither shop B's entry nor the PLATFORM entry about shop A.
            for (String query : List.of(
                    "/api/v1/audit-logs",
                    "/api/v1/audit-logs?shopId=" + shopB.shopId(),
                    "/api/v1/audit-logs?actorId=" + shopB.userId(),
                    "/api/v1/audit-logs?targetType=EXPENSE&targetId=" + bExpense,
                    "/api/v1/audit-logs?action=EXPENSE_CREATED")) {
                String json = body(get(query).header("Authorization", shopA.bearer()));
                assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(json, "$.totalElements")).isZero();
                assertThat(json).doesNotContain(bExpense);
                assertThat(json).doesNotContain("PLATFORM_SHOP_SUSPENDED");
            }

            // Shop B sees its own entry.
            String shopBJson = body(get("/api/v1/audit-logs?action=EXPENSE_CREATED")
                    .header("Authorization", shopB.bearer()));
            assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(shopBJson, "$.totalElements")).isEqualTo(1);
            assertThat(com.jayway.jsonpath.JsonPath.<String>read(shopBJson, "$.content[0].targetId")).isEqualTo(bExpense);
        }
    }

    @Nested
    class Risk {

        @Test
        void crossShopCustomerRiskAndFlagReturn404AndSamePhoneIsIsolated() throws Exception {
            // Create customer in shop B with the same phone and high return history in B's stats.
            String sharedPhone = "01755556666";
            String bCustJson = mockMvc.perform(post("/api/v1/customers").header("Authorization", shopB.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Shop B Buyer\",\"phone\":\"" + sharedPhone + "\",\"tags\":[],\"addresses\":[]}"))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String bCustId = com.jayway.jsonpath.JsonPath.read(bCustJson, "$.id");

            mongoTemplate.getCollection("customers").updateOne(
                    new org.bson.Document("_id", new org.bson.types.ObjectId(bCustId)),
                    new org.bson.Document("$set", new org.bson.Document("stats.totalOrders", 5)
                            .append("stats.deliveredOrders", 1)
                            .append("stats.returnedOrders", 4)));

            // Shop A calling B's customerId on GET risk, PUT risk-flag, POST preview -> 404; B unchanged.
            assertHiddenFromOtherShop("/api/v1/customers/" + bCustId + "/risk");
            mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", bCustId).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"flag\":\"BLOCKED\",\"reason\":\"Cross shop\"}"))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/v1/risk/preview").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"customerId\":\"" + bCustId + "\",\"codAmount\":10000,\"advancePaid\":0}"))
                    .andExpect(status().isNotFound());

            org.bson.Document storedB = mongoTemplate.findById(
                    new org.bson.types.ObjectId(bCustId), org.bson.Document.class, "customers");
            assertThat(storedB.get("riskFlag")).isNull();

            // Same phone in shop A sees a brand new customer (no B data leaked).
            String previewA = body(post("/api/v1/risk/preview").header("Authorization", shopA.bearer())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"phone\":\"" + sharedPhone + "\",\"codAmount\":10000,\"advancePaid\":0}"));
            assertThat(com.jayway.jsonpath.JsonPath.<Integer>read(previewA, "$.score")).isEqualTo(10); // NEW_CUSTOMER only
            assertThat(previewA).doesNotContain("RTO_RATE_HIGH");

            // shopId in flag body is ignored (B still unaffected; A's own customer gets flagged).
            String aCustJson = mockMvc.perform(post("/api/v1/customers").header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"Shop A Buyer\",\"phone\":\"01755557777\",\"tags\":[],\"addresses\":[]}"))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String aCustId = com.jayway.jsonpath.JsonPath.read(aCustJson, "$.id");

            mockMvc.perform(put("/api/v1/customers/{id}/risk-flag", aCustId).header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"shopId\":\"" + shopB.shopId() + "\",\"flag\":\"REQUIRE_ADVANCE\",\"reason\":\"Own shop\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.riskFlag.flag").value("REQUIRE_ADVANCE"));
        }
    }

    @Nested
    class Subscriptions {

        @Test
        void upgradeRequestsAndUsageAreStrictlyIsolatedByShop() throws Exception {
            String bReqId = java.util.UUID.randomUUID().toString();
            String createdB = mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                            .header("Authorization", shopB.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestId\":\"%s\",\"toPlan\":\"STARTER\"}".formatted(bReqId)))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String bId = com.jayway.jsonpath.JsonPath.read(createdB, "$.id");

            // Shop A cannot cancel B's request (404) and does not see it in its list.
            mockMvc.perform(post("/api/v1/subscription/upgrade-requests/{id}/cancel", bId)
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isNotFound());
            String listA = body(get("/api/v1/subscription/upgrade-requests").header("Authorization", shopA.bearer()));
            assertThat(listA).doesNotContain(bId).doesNotContain(shopB.shopId());

            // Orders in shop B never affect shop A's usage counter.
            ProductTestApi products = new ProductTestApi(mockMvc);
            String variantB = ProductTestApi.variantId(products.createOk(shopB.bearer(), "B Item", "B-SUB-1"), 0);
            com.sellerdesk.order.OrderTestApi orders = new com.sellerdesk.order.OrderTestApi(mockMvc);
            orders.createOrder(shopB.bearer(), variantB, 1);

            mockMvc.perform(get("/api/v1/subscription").header("Authorization", shopA.bearer()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.usage.ORDERS_PER_MONTH").value(0));

            // shopId in upgrade request body is ignored; belongs to shopA.
            String aReqId = java.util.UUID.randomUUID().toString();
            String createdA = mockMvc.perform(post("/api/v1/subscription/upgrade-requests")
                            .header("Authorization", shopA.bearer())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"requestId\":\"%s\",\"toPlan\":\"STARTER\",\"shopId\":\"%s\"}"
                                    .formatted(aReqId, shopB.shopId())))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            assertThat(com.jayway.jsonpath.JsonPath.<String>read(createdA, "$.shopId")).isEqualTo(shopA.shopId());
        }

        @Test
        void shopUserCannotAccessPlatformEndpointEvenForOwnShop() throws Exception {
            mockMvc.perform(get("/api/v1/platform/shops/{shopId}", shopA.shopId())
                            .header("Authorization", shopA.bearer()))
                    .andExpect(status().isForbidden());
        }
    }

    @Nested
    class Realtime {

        @Autowired
        private com.sellerdesk.realtime.service.RealtimeWebSocketHandler realtimeHandler;

        /** A socket of {@code owner}'s shop, authenticated with a real ticket from the REST endpoint. */
        private com.sellerdesk.realtime.FakeWebSocketSession socketOf(TestOwner owner, String extraAuthFields)
                throws Exception {
            String ticket = com.jayway.jsonpath.JsonPath.read(body(post("/api/v1/realtime/ticket")
                    .header("Authorization", owner.bearer())), "$.ticket");
            var socket = new com.sellerdesk.realtime.FakeWebSocketSession();
            realtimeHandler.afterConnectionEstablished(socket);
            realtimeHandler.handleMessage(socket, new org.springframework.web.socket.TextMessage(
                    "{\"type\":\"auth\",\"ticket\":\"" + ticket + "\"" + extraAuthFields + "}"));
            assertThat(socket.texts()).containsExactly("{\"type\":\"ready\"}");
            return socket;
        }

        @Test
        void shopASocketNeverReceivesEventsOfShopBActions() throws Exception {
            // shopId of B in the auth message must not move A's socket into B's group.
            var socketA = socketOf(shopA, ",\"shopId\":\"" + shopB.shopId() + "\"");
            var socketB = socketOf(shopB, "");

            // Stock, order and shipment: product + restock + PACKED order + courier booking.
            com.sellerdesk.courier.CourierTestApi courier = new com.sellerdesk.courier.CourierTestApi(mockMvc);
            String[] packed = courier.packedOrder(shopB.bearer(), "B-RT-1");
            courier.sendOk(shopB.bearer(), packed[1]);
            // Return and notification: delivered order → return → receive (creates a notification).
            com.sellerdesk.returns.ReturnTestApi returns = new com.sellerdesk.returns.ReturnTestApi(mockMvc);
            String variant = returns.variantWithStock(shopB.bearer(), "B-RT-2", 5);
            String orderId = returns.orderIn(shopB.bearer(), "DELIVERED",
                    com.sellerdesk.returns.ReturnTestApi.line(variant, 1));
            String returnId = returns.createOk(shopB.bearer(), orderId,
                    com.sellerdesk.returns.ReturnTestApi.line(variant, 1));
            returns.receive(shopB.bearer(), returnId,
                    com.sellerdesk.returns.ReturnTestApi.condition(variant, 1, 0)).andExpect(status().isOk());

            java.util.List<String> want = java.util.List.of("ORDER_CHANGED", "STOCK_CHANGED", "SHIPMENT_CHANGED",
                    "RETURN_CHANGED", "NOTIFICATION_CREATED");
            long deadline = System.nanoTime() + java.time.Duration.ofSeconds(5).toNanos();
            while (System.nanoTime() < deadline
                    && !want.stream().allMatch(t -> socketB.events().stream().anyMatch(e -> e.contains(t)))) {
                Thread.sleep(50);
            }
            for (String type : want) {
                assertThat(socketB.events()).as("shop B receives " + type).anyMatch(e -> e.contains(type));
            }
            Thread.sleep(700); // let trailing debounced pushes finish too
            assertThat(socketA.events()).isEmpty();
            assertThat(String.join("", socketB.events())).doesNotContain(shopB.shopId()).doesNotContain(shopA.shopId());
        }

        @Test
        void ownShopEventsStillArrive() throws Exception {
            var socketA = socketOf(shopA, "");
            var socketB = socketOf(shopB, "");
            ProductTestApi products = new ProductTestApi(mockMvc);
            String variantA = ProductTestApi.variantId(products.createOk(shopA.bearer(), "A Item", "A-RT-1"), 0);
            new com.sellerdesk.order.OrderTestApi(mockMvc).createOrder(shopA.bearer(), variantA, 1);

            assertThat(socketA.awaitEvents(1, java.time.Duration.ofSeconds(3)))
                    .anyMatch(e -> e.contains("ORDER_CHANGED"));
            Thread.sleep(300);
            assertThat(socketB.events()).isEmpty();
        }
    }

    // ---- helpers ----------------------------------------------------------------------

    /**
     * GET {@code path} (a record of shop B) as owner A → {@code 404} with no B data in the body;
     * as owner B → {@code 200}. 404, not 403, so ids of other shops cannot be probed.
     */
    protected void assertHiddenFromOtherShop(String path) throws Exception {
        String body = mockMvc.perform(get(path).header("Authorization", shopA.bearer()))
                .andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(shopB.shopId());

        mockMvc.perform(get(path).header("Authorization", shopB.bearer()))
                .andExpect(status().isOk());
    }

    private String body(MockHttpServletRequestBuilder request) throws Exception {
        ResultActions result = mockMvc.perform(request).andExpect(status().isOk());
        return result.andReturn().getResponse().getContentAsString();
    }

    /** Changes text inside a JWT's payload but keeps the original signature. */
    private static String replaceInPayload(String jwt, String from, String to) {
        String[] parts = jwt.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        assertThat(payload).contains(from);
        String changed = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(payload.replace(from, to).getBytes(StandardCharsets.UTF_8));
        return parts[0] + "." + changed + "." + parts[2];
    }
}
