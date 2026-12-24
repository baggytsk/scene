package scene.withdrawal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.AuthCookies;
import scene.common.security.SceneAuthentication;

/** 회원 탈퇴. 취소 API는 없다: 30일 안에 다시 로그인하면 취소된다 */
@RestController
class WithdrawalController {

    private final WithdrawalService withdrawals;

    WithdrawalController(WithdrawalService withdrawals) {
        this.withdrawals = withdrawals;
    }

    @GetMapping("/me/withdrawal")
    WithdrawalService.WithdrawalPreview previewWithdrawal(SceneAuthentication user) {
        return withdrawals.preview(user.userId());
    }

    /** 세션을 모두 끊으므로 웹(쿠키로 온 요청)은 쿠키도 지운다 */
    @PostMapping("/me/withdrawal")
    ResponseEntity<WithdrawalService.WithdrawalReceipt> requestWithdrawal(SceneAuthentication user,
            @Valid @RequestBody WithdrawalRequest body,
            HttpServletRequest http) {
        WithdrawalService.WithdrawalReceipt receipt =
                withdrawals.request(user.userId(), body.deletePosts(), body.appleAuthorizationCode());
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (http.getHeader(HttpHeaders.AUTHORIZATION) == null) {
            response.header(HttpHeaders.SET_COOKIE, AuthCookies.clearAccess().toString())
                    .header(HttpHeaders.SET_COOKIE, AuthCookies.clearRefresh().toString());
        }
        return response.body(receipt);
    }

    /**
     * @param deletePosts 글 · 댓글 · 사진 · 지난 개인 행사도 지울지
     * @param appleAuthorizationCode 애플 회원만: 방금 애플 확인 창에서 받은 일회용 코드 (5분)
     */
    record WithdrawalRequest(@NotNull Boolean deletePosts, @Nullable @Size(max = 2000) String appleAuthorizationCode) {
    }
}
