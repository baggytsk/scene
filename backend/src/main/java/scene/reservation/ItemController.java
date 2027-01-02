package scene.reservation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 물품 등록 · 예약 · 반납 (FN-4). 승인 · 거절 · 취소는 {@code /clubs/{clubId}/reservations/…}를 함께 쓴다 */
@RestController
class ItemController {

    private final ItemService items;
    private final ItemReservationService reservations;

    ItemController(ItemService items, ItemReservationService reservations) {
        this.items = items;
        this.reservations = reservations;
    }

    @GetMapping("/clubs/{clubId}/items")
    ItemList listItems(SceneAuthentication user, @PathVariable UUID clubId) {
        return reservations.items(clubId, user.userId());
    }

    @GetMapping("/clubs/{clubId}/items/{itemId}")
    ItemDetail item(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID itemId) {
        return reservations.item(clubId, user.userId(), itemId);
    }

    @PostMapping("/clubs/{clubId}/items")
    ResponseEntity<Void> createItem(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody ItemRequest body) {
        UUID created = items.create(clubId, user.userId(), body.input());
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/items/" + created)).build();
    }

    /** 통째로 바꾼다 */
    @PutMapping("/clubs/{clubId}/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateItem(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID itemId,
            @Valid @RequestBody ItemRequest body) {
        items.update(clubId, user.userId(), itemId, body.input());
    }

    /** 순서를 통째로 정한다. 지금 있는 물품과 다르면 409 */
    @PutMapping("/clubs/{clubId}/items/order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void reorderItems(SceneAuthentication user, @PathVariable UUID clubId, @Valid @RequestBody ItemOrderRequest body) {
        items.reorder(clubId, user.userId(), body.itemIds());
    }

    record ItemOrderRequest(@NotNull @Size(max = 500) List<@NotNull UUID> itemIds) {
    }

    /** 시작 전 예약도 취소된다. 빌려 간 채면 409 */
    @DeleteMapping("/clubs/{clubId}/items/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteItem(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID itemId) {
        items.delete(clubId, user.userId(), itemId);
    }

    /** 서울 날짜, 둘 다 포함 */
    @PostMapping("/clubs/{clubId}/items/{itemId}/reservations")
    ResponseEntity<ItemReservationView> reserveItem(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID itemId, @Valid @RequestBody ItemReservationRequest body) {
        ItemReservationView created = reservations.reserve(clubId, user.userId(), itemId, body.startsOn(),
                body.returnsOn(), body.memo());
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/item-reservations/" + created.reservationId()))
                .body(created);
    }

    /** 예약 승인 권한자: 승인 대기 · 대여 중 · 반납 늦음 */
    @GetMapping("/clubs/{clubId}/item-reservations")
    ItemReservationList listItemReservations(SceneAuthentication user, @PathVariable UUID clubId) {
        return reservations.toHandle(clubId, user.userId());
    }

    /** 끝난 내 대여(반납 · 거절 · 취소), 최근 90일 */
    @GetMapping("/clubs/{clubId}/item-reservations/mine")
    ItemReservationList myEndedItemReservations(SceneAuthentication user, @PathVariable UUID clubId) {
        return reservations.myEnded(clubId, user.userId());
    }

    @GetMapping("/clubs/{clubId}/item-reservations/{reservationId}")
    ItemReservationView itemReservation(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID reservationId) {
        return reservations.detail(clubId, user.userId(), reservationId);
    }

    @PostMapping("/clubs/{clubId}/item-reservations/{reservationId}/return")
    ItemReservationView returnItem(SceneAuthentication user, @PathVariable UUID clubId,
            @PathVariable UUID reservationId) {
        return reservations.returnItem(clubId, user.userId(), reservationId);
    }

    /** 이름 규칙은 공간과 같다 */
    record ItemRequest(@NotNull @Pattern(regexp = "[^\\p{Cntrl}]{1,30}") @CleanText String name,
            @Nullable @Size(max = 500) @CleanText String notice, @NotNull ApprovalMode approvalMode,
            @Nullable @Valid PlacesRequest places) {

        ItemRequest {
            name = ProfileText.clean(name);
            notice = ProfileText.clean(notice);
        }

        ItemService.Input input() {
            return new ItemService.Input(name, notice, approvalMode,
                    places == null ? null : new ItemService.Places(places.storage(), places.pickup()));
        }
    }

    /** 부원 모두에게 보인다. 안 보내면(이전 앱) 고칠 때 지금 값, 보냈는데 비면 지운다 */
    record PlacesRequest(@Nullable @Size(max = 50) @CleanText String storage,
            @Nullable @Size(max = 50) @CleanText String pickup) {

        PlacesRequest {
            storage = ProfileText.clean(storage);
            pickup = ProfileText.clean(pickup);
        }
    }

    record ItemReservationRequest(@NotNull LocalDate startsOn, @NotNull LocalDate returnsOn,
            @Nullable @Size(max = 100) String memo) {

        ItemReservationRequest {
            memo = ProfileText.clean(memo);
        }
    }
}
