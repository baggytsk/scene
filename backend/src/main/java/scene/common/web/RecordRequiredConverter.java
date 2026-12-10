package scene.common.web;

import com.fasterxml.jackson.databind.JavaType;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.media.Schema;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * API 문서에서 record의 칸은 {@code @Nullable}이 아니면 필수로 적는다.
 * (swagger-core는 Jackson 2 타입을 넘긴다.) 앱 타입 생성이 이걸 읽어, 언제나 오는 값을 선택 값으로 다루지 않게 한다.
 */
@Component
class RecordRequiredConverter implements ModelConverter {

    @Override
    public @Nullable Schema<?> resolve(AnnotatedType type, ModelConverterContext context,
            Iterator<ModelConverter> chain) {
        if (!chain.hasNext()) {
            return null;
        }
        Schema<?> schema = chain.next().resolve(type, context, chain);
        Class<?> raw = rawClass(type);
        if (raw == null || !raw.isRecord()) {
            return schema;
        }
        Schema<?> target = schema;
        if (schema != null && schema.get$ref() != null) {
            target = context.getDefinedModels().get(raw.getSimpleName());
        }
        if (target == null || target.getProperties() == null) {
            return schema;
        }
        Map<String, Schema> properties = target.getProperties();
        List<String> required = new ArrayList<>(target.getRequired() == null ? List.of() : target.getRequired());
        for (RecordComponent component : raw.getRecordComponents()) {
            boolean nullable = component.getAnnotatedType().isAnnotationPresent(Nullable.class)
                    || component.isAnnotationPresent(Nullable.class);
            String name = component.getName();
            if (!nullable && properties.containsKey(name) && !required.contains(name)) {
                required.add(name);
            }
        }
        required.sort(null);
        target.setRequired(required.isEmpty() ? null : required);
        return schema;
    }

    private static @Nullable Class<?> rawClass(AnnotatedType type) {
        if (type.getType() instanceof Class<?> c) {
            return c;
        }
        if (type.getType() instanceof JavaType javaType) {
            return javaType.getRawClass();
        }
        return null;
    }
}
