package com.sellerdesk.returns.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.sellerdesk.auth.service.UserService;
import com.sellerdesk.common.error.AppException;
import com.sellerdesk.common.error.FieldValidationException;
import com.sellerdesk.common.security.CurrentUser;
import com.sellerdesk.common.transaction.TransactionRunner;
import com.sellerdesk.courier.model.ShipmentStatus;
import com.sellerdesk.courier.service.ShipmentReads;
import com.sellerdesk.courier.service.ShipmentReads.ShipmentFacts;
import com.sellerdesk.inventory.service.InventoryService;
import com.sellerdesk.inventory.service.OrderRef;
import com.sellerdesk.inventory.service.StockLine;
import com.sellerdesk.order.model.OrderStatus;
import com.sellerdesk.order.service.OrderErrors;
import com.sellerdesk.order.service.OrderForReturn;
import com.sellerdesk.order.service.OrderService;
import com.sellerdesk.order.service.ReturnClaim;
import com.sellerdesk.returns.dto.CloseReturnRequest;
import com.sellerdesk.returns.dto.CreateReturnRequest;
import com.sellerdesk.returns.dto.ReceiveReturnRequest;
import com.sellerdesk.returns.model.ReturnItem;
import com.sellerdesk.returns.model.ReturnKind;
import com.sellerdesk.returns.model.ReturnReason;
import com.sellerdesk.returns.model.ReturnRecord;
import com.sellerdesk.returns.model.ReturnSource;
import com.sellerdesk.returns.model.ReturnStatus;
import com.sellerdesk.returns.repository.ReturnQueryRepository;
import com.sellerdesk.returns.repository.ReturnRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.bson.types.ObjectId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Business rules of {@link ReturnService} with every collaborator mocked (docs/modules/RETURNS.md §9). */
class ReturnServiceTest {

    private static final String SHOP = new ObjectId().toHexString();
    private static final String USER = new ObjectId().toHexString();
    private static final String ORDER = new ObjectId().toHexString();
    private static final String RETURN = new ObjectId().toHexString();
    private static final String SHIPMENT = new ObjectId().toHexString();
    private static final String GOOD = new ObjectId().toHexString();
    private static final String TORN = new ObjectId().toHexString();
    private static final Instant NOW = Instant.parse("2026-11-29T10:00:00Z");

    private final ReturnRepository repository = mock(ReturnRepository.class);
    private final ReturnQueryRepository queryRepository = mock(ReturnQueryRepository.class);
    private final OrderService orderService = mock(OrderService.class);
    private final InventoryService inventoryService = mock(InventoryService.class);
    private final ShipmentReads shipmentReads = mock(ShipmentReads.class);
    private final UserService userService = mock(UserService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final TransactionRunner transactionRunner = mock(TransactionRunner.class);
    private final ReturnService service = new ReturnService(repository, queryRepository, new ReturnMapper(currentUser),
            orderService, inventoryService, shipmentReads, userService, currentUser, transactionRunner,
            Clock.fixed(NOW, ZoneOffset.UTC), mock(org.springframework.context.ApplicationEventPublisher.class));

    @BeforeEach
    @SuppressWarnings("unchecked")
    void loggedInAsShopA() {
        when(currentUser.shopId()).thenReturn(SHOP);
        when(currentUser.userId()).thenReturn(USER);
        when(userService.findInShop(USER, SHOP)).thenReturn(Optional.empty());
        when(transactionRunner.run(any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(0)).get());
        when(transactionRunner.runNew(any())).thenAnswer(inv -> ((Supplier<Object>) inv.getArgument(0)).get());
        when(repository.insert(any(ReturnRecord.class))).thenAnswer(inv -> {
            ReturnRecord r = inv.getArgument(0);
            if (r.getId() == null) {
                r.setId(RETURN);
            }
            return r;
        });
    }

    private void orderIs(OrderStatus status, int returnable) {
        when(orderService.forReturn(ORDER)).thenReturn(new OrderForReturn(ORDER, "SD-7", 7, status,
                new ObjectId().toHexString(), "Rahim", "01712345678", List.of(
                new OrderForReturn.Item(new ObjectId().toHexString(), GOOD, "TEE-M", "Tee", "M", 50_000, 30_000L, 3, returnable),
                new OrderForReturn.Item(new ObjectId().toHexString(), TORN, "CAP-1", "Cap", "One", 20_000, null, 1, 1))));
    }

    private static CreateReturnRequest create(ReturnReason reason, String notes, CreateReturnRequest.Line... lines) {
        return new CreateReturnRequest(UUID.randomUUID().toString(), reason, List.of(lines), notes, null);
    }

    private ReturnRecord stored(ReturnStatus status) {
        ReturnRecord r = new ReturnRecord();
        r.setId(RETURN);
        r.setShopId(SHOP);
        r.setOrderId(ORDER);
        r.setOrderNumber("SD-7");
        r.setStatus(status);
        r.setReason(ReturnReason.WRONG_ITEM);
        r.setKind(ReturnKind.AFTER_DELIVERY);
        r.setSource(ReturnSource.MANUAL);
        r.setItems(List.of(item(GOOD, 2), item(TORN, 1)));
        r.setVersion(0L);
        when(repository.findByIdAndShopId(RETURN, SHOP)).thenReturn(Optional.of(r));
        return r;
    }

    private static ReturnItem item(String variantId, int expected) {
        ReturnItem i = new ReturnItem();
        i.setVariantId(variantId);
        i.setSku(variantId.equals(GOOD) ? "TEE-M" : "CAP-1");
        i.setUnitPrice(1000);
        i.setExpectedQuantity(expected);
        return i;
    }

    // ==== Create =========================================================================

    @Nested
    class Create {

        @Test
        void aDeliveredOrderGetsAnAfterDeliveryReturnOfTheRequestedUnitsOnly() {
            orderIs(OrderStatus.DELIVERED, 3);
            when(orderService.applyReturnCreated(eq(ORDER), anyList(), anyString(), isNull()))
                    .thenReturn(new ReturnClaim.Result(OrderStatus.DELIVERED, true));

            var result = service.create(ORDER, create(ReturnReason.WRONG_ITEM, null, new CreateReturnRequest.Line(GOOD, 2)));

            assertThat(result.created()).isTrue();
            assertThat(result.response().kind()).isEqualTo(ReturnKind.AFTER_DELIVERY);
            assertThat(result.response().status()).isEqualTo(ReturnStatus.EXPECTED);
            assertThat(result.response().items()).singleElement()
                    .satisfies(i -> assertThat(i.expectedQuantity()).isEqualTo(2));
            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<ReturnClaim>> claims = ArgumentCaptor.forClass(List.class);
            verify(orderService).applyReturnCreated(eq(ORDER), claims.capture(), eq("Wrong item"), isNull());
            assertThat(claims.getValue()).containsExactly(new ReturnClaim(GOOD, 2, "items[0].quantity"));
            verifyNoInteractions(inventoryService);
        }

        @Test
        void otherWithoutNotesIs400() {
            assertThatThrownBy(() -> service.create(ORDER, create(ReturnReason.OTHER, "  ",
                    new CreateReturnRequest.Line(GOOD, 1))))
                    .isInstanceOf(FieldValidationException.class);
            verifyNoInteractions(orderService);
        }

        @Test
        void onlyShippedOrDeliveredOrders() {
            orderIs(OrderStatus.PACKED, 3);
            assertThatThrownBy(() -> service.create(ORDER, create(ReturnReason.WRONG_ITEM, null,
                    new CreateReturnRequest.Line(GOOD, 1))))
                    .isInstanceOf(AppException.class)
                    .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo(OrderErrors.ORDER_NOT_RETURNABLE));
            verify(orderService, never()).applyReturnCreated(any(), any(), any(), any());
        }

        @Test
        void aVariantNotInTheOrderIs404OnThatLine() {
            orderIs(OrderStatus.DELIVERED, 3);
            assertThatThrownBy(() -> service.create(ORDER, create(ReturnReason.WRONG_ITEM, null,
                    new CreateReturnRequest.Line(GOOD, 1), new CreateReturnRequest.Line(new ObjectId().toHexString(), 1))))
                    .isInstanceOf(AppException.class)
                    .satisfies(e -> {
                        AppException app = (AppException) e;
                        assertThat(app.getStatus().value()).isEqualTo(404);
                        assertThat(app.getFieldErrors()).singleElement()
                                .satisfies(f -> assertThat(f.field()).isEqualTo("items[1].variantId"));
                    });
        }

        @Test
        void aShippedOrderWithAnActiveShipmentIs409() {
            orderIs(OrderStatus.SHIPPED, 3);
            when(shipmentReads.latestForOrder(ORDER)).thenReturn(Optional.of(
                    new ShipmentFacts(SHIPMENT, ORDER, ShipmentStatus.IN_TRANSIT, true, null, "Mock courier")));
            assertThatThrownBy(() -> service.create(ORDER, create(ReturnReason.CUSTOMER_REFUSED, null,
                    new CreateReturnRequest.Line(GOOD, 3))))
                    .isInstanceOf(AppException.class)
                    .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo(OrderErrors.SHIPMENT_ACTIVE));
        }

        @Test
        void aShippedOrderWithAReturnedShipmentIsLinkedAndTakesTheCourierFee() {
            orderIs(OrderStatus.SHIPPED, 3);
            when(shipmentReads.latestForOrder(ORDER)).thenReturn(Optional.of(
                    new ShipmentFacts(SHIPMENT, ORDER, ShipmentStatus.RETURNED, false, 6_000L, "Mock courier")));
            when(orderService.applyReturnCreated(eq(ORDER), anyList(), anyString(), isNull()))
                    .thenReturn(new ReturnClaim.Result(OrderStatus.SHIPPED, true));

            var result = service.create(ORDER, create(ReturnReason.CUSTOMER_REFUSED, null,
                    new CreateReturnRequest.Line(GOOD, 3)));

            assertThat(result.response().kind()).isEqualTo(ReturnKind.RTO);
            assertThat(result.response().shipmentId()).isEqualTo(SHIPMENT);
            assertThat(result.response().returnShippingLoss()).isEqualTo(6_000L);
        }
    }

    // ==== From a returned shipment =======================================================

    @Nested
    class FromShipment {

        @Test
        void claimsEveryRemainingUnit() {
            when(shipmentReads.find(SHIPMENT)).thenReturn(Optional.of(
                    new ShipmentFacts(SHIPMENT, ORDER, ShipmentStatus.RETURNED, false, 5_000L, "Mock courier")));
            orderIs(OrderStatus.SHIPPED, 3);
            when(orderService.applyReturnCreated(eq(ORDER), anyList(), anyString(), isNull()))
                    .thenReturn(new ReturnClaim.Result(OrderStatus.SHIPPED, true));

            assertThat(service.createFromShipment(SHIPMENT)).contains(RETURN);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<ReturnClaim>> claims = ArgumentCaptor.forClass(List.class);
            verify(orderService).applyReturnCreated(eq(ORDER), claims.capture(), eq("Returned by courier"), isNull());
            assertThat(claims.getValue()).extracting(ReturnClaim::variantId, ReturnClaim::quantity)
                    .containsExactly(org.assertj.core.groups.Tuple.tuple(GOOD, 3), org.assertj.core.groups.Tuple.tuple(TORN, 1));
            ArgumentCaptor<ReturnRecord> saved = ArgumentCaptor.forClass(ReturnRecord.class);
            verify(repository).insert(saved.capture());
            assertThat(saved.getValue().getSource()).isEqualTo(ReturnSource.COURIER);
            assertThat(saved.getValue().getReason()).isEqualTo(ReturnReason.CUSTOMER_REFUSED);
            assertThat(saved.getValue().getShipmentId()).isEqualTo(SHIPMENT);
            assertThat(saved.getValue().getReturnShippingLoss()).isEqualTo(5_000L);
        }

        @Test
        void doesNothingWhenTheShipmentAlreadyHasAReturn() {
            when(repository.existsByShopIdAndShipmentId(SHOP, SHIPMENT)).thenReturn(true);
            assertThat(service.createFromShipment(SHIPMENT)).isEmpty();
            verifyNoInteractions(orderService);
        }

        @Test
        void doesNothingWhenTheOrderWasAlreadyReturnedByHand() {
            when(shipmentReads.find(SHIPMENT)).thenReturn(Optional.of(
                    new ShipmentFacts(SHIPMENT, ORDER, ShipmentStatus.RETURNED, false, null, "Mock courier")));
            orderIs(OrderStatus.RETURNED, 0);
            assertThat(service.createFromShipment(SHIPMENT)).isEmpty();
            verify(orderService, never()).applyReturnCreated(any(), any(), any(), any());
            verify(repository, never()).insert(any(ReturnRecord.class));
        }
    }

    // ==== Receive ========================================================================

    @Nested
    class Receive {

        @Test
        void onlyRestockableUnitsGoBackOnTheShelf() {
            stored(ReturnStatus.EXPECTED);
            when(queryRepository.updateIf(eq(SHOP), eq(RETURN), eq(List.of(ReturnStatus.EXPECTED)), isNull(), any()))
                    .thenReturn(true);

            service.receive(RETURN, new ReceiveReturnRequest(List.of(
                    new ReceiveReturnRequest.Line(GOOD, 1, 1), new ReceiveReturnRequest.Line(TORN, 0, 1)), null, null));

            verify(inventoryService).restockReturn(List.of(new StockLine(GOOD, 1)), new OrderRef(ORDER, "SD-7"), RETURN);
        }

        @Test
        void allDamagedMeansNoStockMovement() {
            stored(ReturnStatus.EXPECTED);
            when(queryRepository.updateIf(any(), any(), any(), any(), any())).thenReturn(true);

            service.receive(RETURN, new ReceiveReturnRequest(List.of(
                    new ReceiveReturnRequest.Line(GOOD, 0, 2), new ReceiveReturnRequest.Line(TORN, 0, 1)), null, null));

            verify(inventoryService, never()).restockReturn(anyList(), any(), any());
        }

        @Test
        void aSecondReceiveChangesNothing() {
            stored(ReturnStatus.RECEIVED);

            service.receive(RETURN, new ReceiveReturnRequest(List.of(
                    new ReceiveReturnRequest.Line(GOOD, 2, 0), new ReceiveReturnRequest.Line(TORN, 1, 0)), null, null));

            verify(queryRepository, never()).updateIf(any(), any(), any(), any(), any());
            verifyNoInteractions(inventoryService);
        }

        @Test
        void aClosedReturnCannotBeReceived() {
            stored(ReturnStatus.CLOSED);
            assertThatThrownBy(() -> service.receive(RETURN, new ReceiveReturnRequest(List.of(
                    new ReceiveReturnRequest.Line(GOOD, 2, 0), new ReceiveReturnRequest.Line(TORN, 1, 0)), null, null)))
                    .isInstanceOf(AppException.class)
                    .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo(ReturnErrors.INVALID_RETURN_STATUS));
            verifyNoInteractions(inventoryService);
        }

        @Test
        void moreThanExpectedOrAMissingItemIs400() {
            stored(ReturnStatus.EXPECTED);
            assertThatThrownBy(() -> service.receive(RETURN, new ReceiveReturnRequest(List.of(
                    new ReceiveReturnRequest.Line(GOOD, 2, 1), new ReceiveReturnRequest.Line(TORN, 1, 0)), null, null)))
                    .isInstanceOf(FieldValidationException.class);
            assertThatThrownBy(() -> service.receive(RETURN, new ReceiveReturnRequest(List.of(
                    new ReceiveReturnRequest.Line(GOOD, 2, 0)), null, null)))
                    .isInstanceOf(FieldValidationException.class);
            verifyNoInteractions(inventoryService);
        }
    }

    // ==== Close ==========================================================================

    @Nested
    class Close {

        @Test
        void theLossMustBeKnown() {
            stored(ReturnStatus.RECEIVED);
            assertThatThrownBy(() -> service.close(RETURN, new CloseReturnRequest(null, null)))
                    .isInstanceOf(AppException.class)
                    .satisfies(e -> assertThat(((AppException) e).getCode()).isEqualTo(ReturnErrors.RETURN_LOSS_REQUIRED));
        }

        @Test
        void closingANeverReceivedReturnNeedsNotes() {
            stored(ReturnStatus.EXPECTED);
            assertThatThrownBy(() -> service.close(RETURN, new CloseReturnRequest(0L, null)))
                    .isInstanceOf(FieldValidationException.class);
            verify(queryRepository, never()).updateIf(any(), any(), any(), any(), any());
        }

        @Test
        void closedTwiceIsFine() {
            stored(ReturnStatus.CLOSED);
            assertThat(service.close(RETURN, null).status()).isEqualTo(ReturnStatus.CLOSED);
            verify(queryRepository, never()).updateIf(any(), any(), any(), any(), any());
        }
    }
}
