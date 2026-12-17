package scene.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.stereotype.Service;
import scene.event.NoEventManager;
import scene.event.RequiresEventManager;

/**
 * 행사 관리자 검사를 빠뜨리지 못하게 한다 (동아리 권한 규칙과 같은 두 줄).
 * 기준은 {@code UUID eventId} 매개변수라서, 신청 · 명단 서비스가 생겨도 저절로 걸린다.
 */
class EventManagerArchTest {

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("scene");

    @Test
    void eventId를_받는_서비스_메서드는_행사_관리자_애너테이션을_단다() {
        methods().that().areDeclaredInClassesThat().areAnnotatedWith(Service.class)
                .and().arePublic()
                .and(takeEventId())
                .should().beAnnotatedWith(RequiresEventManager.class)
                .orShould().beAnnotatedWith(NoEventManager.class)
                .check(MAIN);
    }

    @Test
    void 행사_관리자_애너테이션_메서드는_UUID_eventId_매개변수를_갖는다() {
        List<String> broken = MAIN.stream()
                .flatMap(c -> c.getMethods().stream())
                .filter(m -> m.isAnnotatedWith(RequiresEventManager.class))
                .map(JavaMethod::reflect)
                .filter(m -> !hasEventIdParameter(m))
                .map(Method::toGenericString)
                .toList();
        assertThat(broken).isEmpty();
    }

    private static DescribedPredicate<JavaMethod> takeEventId() {
        return DescribedPredicate.describe("take UUID eventId", m -> hasEventIdParameter(m.reflect()));
    }

    private static boolean hasEventIdParameter(Method method) {
        return Arrays.stream(method.getParameters())
                .anyMatch(p -> p.getType() == UUID.class && p.getName().equals("eventId"));
    }
}
