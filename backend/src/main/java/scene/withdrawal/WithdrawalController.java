package scene.withdrawal;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import scene.common.security.AuthCookies;
import scene.common.security.SceneAuthentication;

/** 회원 탈퇴: 신청(방금 다시 로그인한 증거가 있어야 한다)과 취소(30일 안에 다시 로그인한 뒤 직접) */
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
            @CookieValue(name = AuthCookies.WITHDRAWAL, required = false) @Nullable String webProof,
            HttpServletRequest http) {
        WithdrawalService.WithdrawalReceipt receipt =
                withdrawals.request(user.userId(), body.deletePosts(), new WithdrawalService.Proof(
                        body.appleAuthorizationCode(), body.kakao() == null ? null : new WithdrawalService.BrowserCode(
                                body.kakao().code(), body.kakao().codeVerifier()), webProof));
        ResponseEntity.BodyBuilder response = ResponseEntity.ok();
        if (http.getHeader(HttpHeaders.AUTHORIZATION) == null) {
            response.header(HttpHeaders.SET_COOKIE, AuthCookies.clearAccess().toString())
                    .header(HttpHeaders.SET_COOKIE, AuthCookies.clearRefresh().toString())
                    .header(HttpHeaders.SET_COOKIE, AuthCookies.clearWithdrawal().toString());
        }
        return response.body(receipt);
    }

    /** 대기 중이 아니면 아무것도 바꾸지 않고 204 */
    @DeleteMapping("/me/withdrawal")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelWithdrawal(SceneAuthentication user) {
        withdrawals.cancel(user.userId());
    }

    /**
     * @param deletePosts 글 · 댓글 · 사진 · 지난 개인 행사도 지울지
     * @param appleAuthorizationCode 애플 회원만: 방금 애플 확인 창에서 받은 일회용 코드 (5분)
     * @param kakao 앱의 카카오 · 구글 회원: 방금 다시 로그인하고 받은 일회용 코드 (1분). 웹은 쿠키로 온다.
     *              이름은 카카오뿐이던 때의 것이고, 어느 쪽인지는 코드가 안다
     */
    record WithdrawalRequest(@NotNull Boolean deletePosts, @Nullable @Size(max = 2000) String appleAuthorizationCode,
            @Nullable @Valid KakaoProof kakao) {
    }

    record KakaoProof(@NotNull @Size(max = 64) String code, @NotNull @Size(max = 128) String codeVerifier) {
    }
}
