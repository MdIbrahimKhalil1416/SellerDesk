package com.sellerdesk.cod.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.cod.dto.CodRequests;
import com.sellerdesk.cod.dto.CodResponses;
import com.sellerdesk.cod.model.Payment;
import com.sellerdesk.cod.model.PaymentMethod;
import com.sellerdesk.cod.model.Settlement;
import com.sellerdesk.cod.model.SettlementItem;
import com.sellerdesk.cod.model.SettlementStatus;
import com.sellerdesk.cod.repository.SettlementQueryRepository;
import com.sellerdesk.cod.repository.SettlementRepository;
import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.courier.model.CourierCode;
import com.sellerdesk.courier.model.SettlementState;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.service.CodShipments;
import com.sellerdesk.shop.service.ShopService;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.query.Update;

/** Business rules of {@link SettlementService} with every collaborator mocked (docs/modules/COD.md §8). */
class SettlementServiceTest {

    private static final String SHOP = new ObjectId().toHexString();
    private static final String USER = new ObjectId().toHexString();
    private static final String SETTLEMENT = new ObjectId().toHexString();
    private static final String S1 = new ObjectId().toHexString();
    private static final String S2 = new ObjectId().toHexString();
    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final SettlementRepository repository = mock(SettlementRepository.class);
    private final SettlementQueryRepository queryRepository = mock(SettlementQueryRepository.class);
    private final CodShipments codShipments = mock(CodShipments.class);
    private final ShopService shopService = mock(ShopService.class);
    private final UserService userService = mock(UserService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final TransactionRunner transactionRunner = mock(TransactionRunner.class);
    private final SettlementService service = new SettlementService(repository, queryRepository, new SettlementMapper(currentUser),
            codShipments, shopService, userService, currentUser, transactionRunner, Clock.fixed(NOW, ZoneOffset.UTC),
            mock(org.springframework.context.ApplicationEventPublisher.class));

    @BeforeEach
    @SuppressWarnings("unchecked")
    void loggedIn() {
        when(currentUser.shopId()).thenReturn(SHOP);
        when(currentUser.userId()).thenReturn(USER);
        when(userService.findInShop(USER, SHOP)).thenReturn(Optional.empty());
        when(transactionRunner.run(any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(0)).get());
        when(repository.insert(any(Settlement.class))).thenAnswer(inv -> inv.getArgument(0));
        when(shopService.nextSettlementNumber()).thenReturn(7L);
    }

    private static CodShipments.Row row(String id, ShipmentStatus outcome, Long payout, SettlementState state, String settlementId) {
        return new CodShipments.Row(id, new ObjectId().toHexString(), "SD-" + id.substring(20), "MCK", CourierCode.MOCK,
                outcome, 125_000, 125_000L, false, 6_000L, 1_250L, null, payout,
                Instant.parse("2026-11-27T08:00:00Z"), state, settlementId);
    }

    private void shipmentsAre(CodShipments.Row... rows) {
        Map<String, CodShipments.Row> map = new LinkedHashMap<>();
        for (CodShipments.Row r : rows) {
            map.put(r.shipmentId(), r);
        }
        when(codShipments.find(anyCollection())).thenReturn(map);
    }

    private static CodRequests.CreateSettlement create(String... ids) {
        return new CodRequests.CreateSettlement(UUID.randomUUID().toString(), CourierCode.MOCK, List.of(ids), null, null, null, null);
    }

    private static AppException app(Throwable e) {
        return (AppException) e;
    }

    @Nested
    class Create {

        @Test
        void expectedAmountIsTheServerSideSumAndShipmentsAreClaimedInTheTransaction() {
            shipmentsAre(row(S1, ShipmentStatus.DELIVERED, 117_750L, SettlementState.OPEN, null),
                    row(S2, ShipmentStatus.RETURNED, -6_000L, SettlementState.OPEN, null));
            when(codShipments.claimForSettlement(any(), eq(CourierCode.MOCK), any())).thenReturn(2L);

            var result = service.create(create(S1, S2));

            assertThat(result.created()).isTrue();
            CodResponses.Settlement s = result.settlement();
            assertThat(s.number()).isEqualTo("STL-7");
            assertThat(s.expectedAmount()).isEqualTo(111_750);
            assertThat(s.receivedAmount()).isZero();
            assertThat(s.difference()).isEqualTo(-111_750);
            assertThat(s.status()).isEqualTo(SettlementStatus.PENDING);
            assertThat(s.periodFrom()).hasToString("2026-11-27");
            verify(codShipments).claimForSettlement(eq(s.id()), eq(CourierCode.MOCK), eq(List.of(S1, S2)));
        }

        @Test
        void fewerClaimedThanAskedRollsBackWith409() {
            shipmentsAre(row(S1, ShipmentStatus.DELIVERED, 117_750L, SettlementState.OPEN, null),
                    row(S2, ShipmentStatus.DELIVERED, 50_000L, SettlementState.OPEN, null));
            when(codShipments.claimForSettlement(any(), any(), any())).thenReturn(1L); // a parallel settlement took one

            assertThatThrownBy(() -> service.create(create(S1, S2)))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.SHIPMENT_ALREADY_SETTLED));
        }

        @Test
        void aShipmentAlreadyInASettlementCannotJoinAnother() {
            shipmentsAre(row(S1, ShipmentStatus.DELIVERED, 117_750L, SettlementState.IN_SETTLEMENT, SETTLEMENT));

            assertThatThrownBy(() -> service.create(create(S1)))
                    .satisfies(e -> {
                        assertThat(app(e).getCode()).isEqualTo(CodErrors.SHIPMENT_NOT_SETTLEABLE);
                        assertThat(app(e).getFieldErrors()).singleElement()
                                .satisfies(f -> assertThat(f.field()).isEqualTo("shipmentIds[0]"));
                    });
            verify(repository, never()).insert(any(Settlement.class));
        }

        @Test
        void missingFeesUnknownIdsAndAReturnsOnlyTotalAreRefused() {
            shipmentsAre(row(S1, ShipmentStatus.DELIVERED, null, null, null));
            assertThatThrownBy(() -> service.create(create(S1)))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.SHIPMENT_NOT_SETTLEABLE));

            shipmentsAre();
            assertThatThrownBy(() -> service.create(create(S1)))
                    .satisfies(e -> assertThat(app(e).getStatus().value()).isEqualTo(404));

            shipmentsAre(row(S2, ShipmentStatus.RETURNED, -6_000L, SettlementState.OPEN, null));
            assertThatThrownBy(() -> service.create(create(S2)))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.SETTLEMENT_NOT_POSITIVE));
            verify(shopService, never()).nextSettlementNumber();
        }

        @Test
        void theSameShipmentTwiceIs400() {
            assertThatThrownBy(() -> service.create(create(S1, S1))).isInstanceOf(AppException.class)
                    .satisfies(e -> assertThat(app(e).getStatus().value()).isEqualTo(400));
        }
    }

    @Nested
    class Payments {

        private Settlement stored(SettlementStatus status, long expected, long... paid) {
            Settlement s = new Settlement();
            s.setId(SETTLEMENT);
            s.setShopId(SHOP);
            s.setNumber(3);
            s.setProvider(CourierCode.MOCK);
            s.setStatus(status);
            s.setExpectedAmount(expected);
            List<Payment> payments = new ArrayList<>();
            for (long p : paid) {
                payments.add(new Payment(p, NOW, PaymentMethod.BANK, null, UUID.randomUUID().toString(), USER, "U", NOW));
            }
            s.setPayments(payments);
            s.setReceivedAmount(payments.stream().mapToLong(Payment::amount).sum());
            s.setItems(List.of(new SettlementItem(S1, "o", "SD-1", "MCK", ShipmentStatus.DELIVERED, 0, null, null, null, null,
                    expected, NOW)));
            s.setVersion(4L);
            when(repository.findByIdAndShopId(SETTLEMENT, SHOP)).thenReturn(Optional.of(s));
            return s;
        }

        private Update captureUpdate() {
            ArgumentCaptor<Update> update = ArgumentCaptor.forClass(Update.class);
            verify(queryRepository).updateIf(eq(SHOP), eq(SETTLEMENT), eq(4L), any(), update.capture());
            return update.getValue();
        }

        private CodRequests.RecordPayment pay(long amount) {
            return new CodRequests.RecordPayment(UUID.randomUUID().toString(), amount, NOW, PaymentMethod.BKASH, "TRX1");
        }

        @Test
        void lessThanExpectedIsPartialWithANegativeDifference() {
            stored(SettlementStatus.PENDING, 218_550);
            when(queryRepository.updateIf(any(), any(), anyLong(), any(), any())).thenReturn(true);

            service.recordPayment(SETTLEMENT, pay(218_050));

            var set = captureUpdate().getUpdateObject().get("$set", org.bson.Document.class);
            assertThat(set.get("receivedAmount")).isEqualTo(218_050L);
            assertThat(set.get("difference")).isEqualTo(-500L);
            assertThat(set.get("status")).isEqualTo(SettlementStatus.PARTIAL);
        }

        @Test
        void theRestMakesItSettled() {
            stored(SettlementStatus.PARTIAL, 218_550, 218_050);
            when(queryRepository.updateIf(any(), any(), anyLong(), any(), any())).thenReturn(true);

            service.recordPayment(SETTLEMENT, pay(500));

            var set = captureUpdate().getUpdateObject().get("$set", org.bson.Document.class);
            assertThat(set.get("receivedAmount")).isEqualTo(218_550L);
            assertThat(set.get("difference")).isEqualTo(0L);
            assertThat(set.get("status")).isEqualTo(SettlementStatus.SETTLED);
        }

        @Test
        void aPaymentWhileDisputedKeepsItDisputed() {
            stored(SettlementStatus.DISPUTED, 1_000);
            when(queryRepository.updateIf(any(), any(), anyLong(), any(), any())).thenReturn(true);

            service.recordPayment(SETTLEMENT, pay(1_000));

            assertThat(captureUpdate().getUpdateObject().get("$set", org.bson.Document.class).get("status"))
                    .isEqualTo(SettlementStatus.DISPUTED);
        }

        @Test
        void aSettledOrVoidSettlementTakesNoMorePayments() {
            stored(SettlementStatus.SETTLED, 1_000, 1_000);
            assertThatThrownBy(() -> service.recordPayment(SETTLEMENT, pay(1)))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.SETTLEMENT_CLOSED));
            verify(queryRepository, never()).updateIf(any(), any(), anyLong(), any(), any());
        }

        @Test
        void theSamePaymentRequestIsRecordedOnce() {
            Settlement s = stored(SettlementStatus.PARTIAL, 1_000, 400);
            String requestId = s.getPayments().get(0).requestId();

            service.recordPayment(SETTLEMENT, new CodRequests.RecordPayment(requestId, 400L, NOW, PaymentMethod.BANK, null));
            verify(queryRepository, never()).updateIf(any(), any(), anyLong(), any(), any());

            assertThatThrownBy(() -> service.recordPayment(SETTLEMENT,
                    new CodRequests.RecordPayment(requestId, 401L, NOW, PaymentMethod.BANK, null)))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.REQUEST_ID_REUSED));
        }

        @Test
        void aPaymentInTheFutureIs400() {
            stored(SettlementStatus.PENDING, 1_000);
            assertThatThrownBy(() -> service.recordPayment(SETTLEMENT, new CodRequests.RecordPayment(UUID.randomUUID().toString(),
                    100L, NOW.plusSeconds(3_600), PaymentMethod.CASH, null)))
                    .satisfies(e -> assertThat(app(e).getStatus().value()).isEqualTo(400));
        }

        @Test
        void disputeThenResolveGoesBackToTheStatusFromTheAmounts() {
            stored(SettlementStatus.PARTIAL, 1_000, 400);
            when(queryRepository.updateIf(any(), any(), anyLong(), any(), any())).thenReturn(true);
            service.dispute(SETTLEMENT, "Courier says SD-4 was returned");
            assertThat(captureUpdate().getUpdateObject().get("$set", org.bson.Document.class).get("status"))
                    .isEqualTo(SettlementStatus.DISPUTED);

            org.mockito.Mockito.clearInvocations(queryRepository);
            stored(SettlementStatus.DISPUTED, 1_000, 400);
            when(queryRepository.updateIf(any(), any(), anyLong(), any(), any())).thenReturn(true);
            service.resolve(SETTLEMENT, "Agreed with the courier");
            assertThat(captureUpdate().getUpdateObject().get("$set", org.bson.Document.class).get("status"))
                    .isEqualTo(SettlementStatus.PARTIAL);
        }

        @Test
        void resolveNeedsADisputeAndVoidNeedsPendingWithoutPayments() {
            stored(SettlementStatus.PENDING, 1_000);
            assertThatThrownBy(() -> service.resolve(SETTLEMENT, null))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.INVALID_SETTLEMENT_STATUS));
            stored(SettlementStatus.PARTIAL, 1_000, 10);
            assertThatThrownBy(() -> service.voidSettlement(SETTLEMENT, "wrong"))
                    .satisfies(e -> assertThat(app(e).getCode()).isEqualTo(CodErrors.INVALID_SETTLEMENT_STATUS));
            verify(codShipments, never()).releaseFromSettlement(any());
        }

        @Test
        void voidReleasesTheShipments() {
            stored(SettlementStatus.PENDING, 1_000);
            when(queryRepository.updateIf(any(), any(), anyLong(), any(), any())).thenReturn(true);
            service.voidSettlement(SETTLEMENT, "Created by mistake");
            verify(codShipments).releaseFromSettlement(SETTLEMENT);
        }
    }
}
