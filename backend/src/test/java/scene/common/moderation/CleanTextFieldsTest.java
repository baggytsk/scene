package scene.common.moderation;

import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** 새 글자 칸을 만들 때 금칙어 검사를 빠뜨리지 않게: 달거나, 달지 않는 이유가 있는 칸으로 적는다 */
class CleanTextFieldsTest {

    /** 보는 사람이 정해져 있는 칸 (실명 · 신청 정보 · 이유 · 메모). 신고 설명 · 반려 사유는 나쁜 말을 옮겨 적을 수 있어야 한다 */
    private static final Set<String> LIMITED_READERS = Set.of(
            "SignupRequest.realName", "RealNameRequest.realName", "ApplyRequest.realName", "ApplyRequest.reason",
            "ReviewRejectRequest.reason", "ReportRequest.detail",
            "ItemReservationRequest.memo", "BlockRequest.memo", "ReturnRequest.message",
            "EventApplyRequest.realName", "EventApplyRequest.contact", "EventApplyRequest.affiliation",
            "EventApplyRequest.depositorName",
            "BankAccountRequest.bankName", "BankAccountRequest.accountNumber", "BankAccountRequest.accountHolder");

    /** 사람이 쓰는 글이 아닌 칸 */
    private static final Set<String> NOT_WRITING = Set.of(
            "SignupRequest.signupToken", "NicknameCheckRequest.signupToken",
            "AppleTokenRequest.identityToken", "AppleTokenRequest.nonce",
            "ExchangeRequest.code", "ExchangeRequest.codeVerifier", "RefreshRequest.refreshToken",
            "PushDeviceRequest.token", "WithdrawalRequest.appleAuthorizationCode",
            "EventBody.externalUrl", "EventBody.instagramUrl", "ImportRowRequest.posterMd5",
            "SheetPosterRequest.fileId", "ReservationRequest.agreedNoticeHash", "ForceNameRequest.seenName");

    @Test
    void 요청의_글자_칸은_금칙어를_보거나_예외로_적혀_있다() {
        Set<String> unchecked = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("scene").stream()
                .filter(c -> c.isRecord() && c.getSimpleName().matches(".*(Request|Body)"))
                .map(JavaClass::reflect)
                .flatMap(type -> Arrays.stream(type.getRecordComponents())
                        .filter(c -> c.getType() == String.class && !checked(type, c))
                        .map(c -> type.getSimpleName() + "." + c.getName()))
                .collect(Collectors.toCollection(TreeSet::new));

        Set<String> allowed = new TreeSet<>(LIMITED_READERS);
        allowed.addAll(NOT_WRITING);
        assertThat(unchecked).isEqualTo(allowed);
    }

    private static boolean checked(Class<?> type, RecordComponent component) {
        try {
            return component.isAnnotationPresent(CleanText.class)
                    || type.getDeclaredField(component.getName()).isAnnotationPresent(CleanText.class);
        } catch (NoSuchFieldException e) {
            throw new IllegalStateException(e);
        }
    }
}
