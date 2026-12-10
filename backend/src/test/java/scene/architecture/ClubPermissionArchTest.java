package scene.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Service;
import scene.club.ClubGenreRepository;
import scene.club.ClubMembershipRepository;
import scene.club.ClubRoleRepository;
import scene.club.MembershipHistoryRepository;
import scene.club.NoClubPermission;
import scene.club.RequiresClubMember;
import scene.club.RequiresClubPermission;

/**
 * 동아리 권한 검사를 빠뜨리지 못하게 한다 (ADR-001 "빠뜨리면 내부 정보가 샘").
 * 기준은 패키지가 아니라 {@code UUID clubId} 매개변수라서, 예약 · 게시판 패키지가 생겨도 저절로 걸린다.
 */
class ClubPermissionArchTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("scene");

    /** 동아리 안 표 리포지토리. 새 동아리 안 표를 만들면 여기에 더한다 */
    private static final List<Class<?>> CLUB_INTERNAL_REPOSITORIES = List.of(
            ClubRoleRepository.class, ClubMembershipRepository.class, MembershipHistoryRepository.class,
            ClubGenreRepository.class);

    @Test
    void clubId를_받는_서비스_메서드는_권한_애너테이션을_단다() {
        methods().that().areDeclaredInClassesThat().areAnnotatedWith(Service.class)
                .and().arePublic()
                .and(takeClubId())
                .should().beAnnotatedWith(RequiresClubMember.class)
                .orShould().beAnnotatedWith(RequiresClubPermission.class)
                .orShould().beAnnotatedWith(NoClubPermission.class)
                .allowEmptyShould(true)
                .check(MAIN);
    }

    @Test
    void 권한_애너테이션_메서드는_UUID_clubId_매개변수를_갖는다() {
        List<String> broken = MAIN.stream()
                .flatMap(c -> c.getMethods().stream())
                .filter(m -> m.isAnnotatedWith(RequiresClubMember.class)
                        || m.isAnnotatedWith(RequiresClubPermission.class))
                .map(JavaMethod::reflect)
                .filter(m -> !hasClubIdParameter(m))
                .map(Method::toGenericString)
                .toList();
        assertThat(broken).isEmpty();
    }

    @Test
    void 동아리_안_표_리포지토리는_JpaRepository를_상속하지_않는다() {
        for (Class<?> repository : CLUB_INTERNAL_REPOSITORIES) {
            assertThat(JpaRepository.class.isAssignableFrom(repository))
                    .as("%s는 findById로 다른 동아리 행을 읽을 수 있다", repository.getSimpleName())
                    .isFalse();
        }
    }

    private static DescribedPredicate<JavaMethod> takeClubId() {
        return DescribedPredicate.describe("take UUID clubId", m -> hasClubIdParameter(m.reflect()));
    }

    private static boolean hasClubIdParameter(Method method) {
        return Arrays.stream(method.getParameters())
                .anyMatch(p -> p.getType() == UUID.class && p.getName().equals("clubId"));
    }

    @Test
    void 매개변수_이름이_클래스_파일에_남아_있다() throws NoSuchMethodException {
        // -parameters가 빠지면 위 두 규칙이 아무 메서드도 못 찾고 조용히 통과한다
        Method create = scene.club.ClubCreationService.class.getMethod("create", long.class,
                scene.club.ClubCreationService.NewClub.class);
        assertThat(create.getParameters()).allMatch(Parameter::isNamePresent);
    }
}
