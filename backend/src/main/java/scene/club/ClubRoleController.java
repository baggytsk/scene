package scene.club;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.util.EnumSet;
import java.util.Set;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.moderation.CleanText;
import scene.common.security.SceneAuthentication;
import scene.user.ProfileText;

/** 역할 · 가입 설정 · 역할 지정 · 소유자 넘기기 · 기록 (FN-2 · 42) */
@RestController
class ClubRoleController {

    private final ClubRoleService roles;
    private final ClubHistoryQueryService history;

    ClubRoleController(ClubRoleService roles, ClubHistoryQueryService history) {
        this.roles = roles;
        this.history = history;
    }

    @GetMapping("/clubs/{clubId}/roles")
    MembershipQueryService.Items<ClubRoleService.RoleItem> list(@PathVariable UUID clubId) {
        return roles.roles(clubId);
    }

    @PostMapping("/clubs/{clubId}/roles")
    ResponseEntity<ClubRoleService.RoleItem> create(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody RoleRequest body) {
        ClubRoleService.RoleItem role = roles.create(clubId, user.userId(), body.name(), body.permissionSet());
        return ResponseEntity.created(URI.create("/clubs/" + clubId + "/roles/" + role.roleId())).body(role);
    }

    /** 이름 · 권한을 통째로 바꾼다 */
    @PutMapping("/clubs/{clubId}/roles/{roleId}")
    ClubRoleService.RoleItem update(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID roleId,
            @Valid @RequestBody RoleRequest body) {
        return roles.update(clubId, user.userId(), roleId, body.name(), body.permissionSet(),
                body.permissionsVersion() != null);
    }

    /** 그 역할의 부원은 가입 기본 역할로 옮겨진다 */
    @DeleteMapping("/clubs/{clubId}/roles/{roleId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID roleId) {
        roles.delete(clubId, user.userId(), roleId);
    }

    @PutMapping("/clubs/{clubId}/join-settings")
    ClubRoleService.JoinSettings joinSettings(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody JoinSettingsRequest body) {
        return roles.changeJoinSettings(clubId, user.userId(), body.joinPolicy(), body.defaultJoinRoleId());
    }

    /** 여러 명(한 명도) 역할 지정. 하나라도 안 되면 아무도 바뀌지 않는다 */
    @PutMapping("/clubs/{clubId}/members/roles")
    AssignResponse assign(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody AssignRequest body) {
        return new AssignResponse(roles.assignRole(clubId, user.userId(), body.userIds(), body.roleId()));
    }

    /** 한 사람에게 매니저 이름과 권한을 정한다. 이미 매니저면 고친다. 그만두게 할 때는 다른 역할을 지정한다 */
    @PutMapping("/clubs/{clubId}/members/{userId}/manager")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setManager(SceneAuthentication user, @PathVariable UUID clubId, @PathVariable UUID userId,
            @Valid @RequestBody ManagerRequest body) {
        roles.setManager(clubId, user.userId(), userId, body.name(), body.permissions(),
                body.permissionsVersion() != null);
    }

    /** 넘긴 뒤 내 역할을 고를 수 있다 (비우면 지금 역할 그대로) */
    @PostMapping("/clubs/{clubId}/owner-transfer")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void transfer(SceneAuthentication user, @PathVariable UUID clubId,
            @Valid @RequestBody TransferRequest body) {
        roles.transferOwner(clubId, user.userId(), body.userId(), body.previousOwnerRoleId());
    }

    /** 가입 · 역할 지정 기록. 최근순, 커서는 앞 응답의 {@code nextCursor}를 그대로 */
    @GetMapping("/clubs/{clubId}/history/members")
    ClubHistoryQueryService.HistoryPage<ClubHistoryQueryService.MemberRecord> memberHistory(@PathVariable UUID clubId,
            @RequestParam(required = false) @Nullable UUID userId,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return history.members(clubId, userId, cursor, size);
    }

    /** 역할 만들기 · 바꾸기 · 지우기 기록 */
    @GetMapping("/clubs/{clubId}/history/roles")
    ClubHistoryQueryService.HistoryPage<ClubHistoryQueryService.RoleRecord> roleHistory(@PathVariable UUID clubId,
            @RequestParam(required = false) @Nullable @Size(max = 64) String cursor,
            @RequestParam(defaultValue = "20") @Min(1) @Max(50) int size) {
        return history.roles(clubId, cursor, size);
    }

    /**
     * 이름은 NFC · 앞뒤 공백 정리 뒤 1~20자(코드 포인트), 제어 문자 없음. 권한은 Set이라 겹치면 하나로.
     *
     * @param permissionsVersion 물품 관리 · 게시글 관리를 따로 아는 앱은 2. 없으면 옛 앱으로 보고 짝 권한을 맞춘다
     */
    record RoleRequest(@NotNull @Pattern(regexp = "[^\\p{Cntrl}]{1,20}") @CleanText String name,
            @NotNull Set<ClubPermission> permissions, @Nullable @Min(2) @Max(2) Integer permissionsVersion) {

        RoleRequest {
            name = ProfileText.clean(name);
        }

        Set<ClubPermission> permissionSet() {
            return permissions.isEmpty() ? EnumSet.noneOf(ClubPermission.class) : EnumSet.copyOf(permissions);
        }
    }

    /** 이름 규칙과 {@code permissionsVersion}은 역할과 같다. 권한에는 운영 권한이 하나는 있어야 한다 */
    record ManagerRequest(@NotNull @Pattern(regexp = "[^\\p{Cntrl}]{1,20}") @CleanText String name,
            @NotNull Set<ClubPermission> permissions, @Nullable @Min(2) @Max(2) Integer permissionsVersion) {

        ManagerRequest {
            name = ProfileText.clean(name);
        }
    }

    record JoinSettingsRequest(@NotNull JoinPolicy joinPolicy, @NotNull UUID defaultJoinRoleId) {
    }

    record AssignRequest(@NotNull @Size(min = 1, max = 100) Set<UUID> userIds, @NotNull UUID roleId) {
    }

    record AssignResponse(int changed) {
    }

    record TransferRequest(@NotNull UUID userId, @Nullable UUID previousOwnerRoleId) {
    }
}
