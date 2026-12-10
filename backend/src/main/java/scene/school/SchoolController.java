package scene.school;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import scene.common.code.Region;
import scene.common.sql.Like;

/** 학교 고르기 (FN-22). 공개 */
@RestController
class SchoolController {

    static final int LIMIT = 20;

    private final JdbcClient jdbc;

    SchoolController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** 이름에 {@code q}가 든 학교를 이름순으로 20개 */
    @GetMapping("/schools")
    SchoolList search(@RequestParam @NotBlank @Size(max = 50) String q) {
        List<SchoolItem> items = jdbc.sql("""
                        SELECT public_id, name, region FROM schools
                        WHERE lower(name) LIKE lower(:pattern)
                        ORDER BY name COLLATE "C"
                        LIMIT :limit
                        """)
                .param("pattern", Like.contains(q.strip()))
                .param("limit", LIMIT)
                .query((rs, row) -> new SchoolItem(rs.getObject("public_id", UUID.class), rs.getString("name"),
                        Region.valueOf(rs.getString("region"))))
                .list();
        return new SchoolList(items);
    }

    record SchoolList(List<SchoolItem> items) {
    }

    record SchoolItem(UUID schoolId, String name, Region region) {
    }
}
