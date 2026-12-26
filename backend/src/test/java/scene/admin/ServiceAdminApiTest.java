package scene.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import scene.TestcontainersConfiguration;
import scene.auth.ClientType;
import scene.notification.Fixtures;
import scene.support.MutableClock;
import scene.support.TestClockConfiguration;
import scene.support.TestTokens;
import scene.support.TruncateTables;
import scene.user.UserStatus;

/** 서비스 관리자 목록 · 추가 · 빼기, 이유 지우기 (FN-51) */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestTokens.class, TestClockConfiguration.class})
@ExtendWith(MutableClock.Reset.class)
@TruncateTables
class ServiceAdminApiTest {

    @Autowired
    MockMvc mockMvc;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    TransactionTemplate tx;
    @Autowired
    TestTokens testTokens;
    @Autowired
    MutableClock clock;
    @Autowired
    AdminReasonCleanupJob cleanup;

    private Person first;

    @BeforeEach
    void setUp() {
        first = admin("첫관리자");
    }

    @Test
    void 추가하면_바로_관리자이고_빼면_다음_요청부터_막힌다() throws Exception {
        Person next = person("새관리자");
        new Fixtures(jdbc, tx).club("크루", next.id());
        as(next, get("/admin/admins")).andExpect(status().isForbidden());

        as(first, get("/admin/admins/candidate").param("nickname", " 새관리자 ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(next.login().userPublicId().toString()))
                .andExpect(jsonPath("$.clubs[0]").value("크루"))
                .andExpect(jsonPath("$.serviceAdmin").value(false));
        grant(first, next).andExpect(status().isNoContent());
        grant(first, next).andExpect(status().isNoContent());

        as(next, get("/admin/admins")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[?(@.nickname == '새관리자')].grantedBy").value("첫관리자"));
        revoke(first, next).andExpect(status().isNoContent());
        revoke(first, next).andExpect(status().isNoContent());
        as(next, get("/admin/admins")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForList("SELECT action FROM admin_actions WHERE admin_user_id = ? AND subject_user_id = ? ORDER BY id",
                String.class, first.id(), next.id())).containsExactly("ADMIN_GRANTED", "ADMIN_REVOKED");
    }

    @Test
    void 닉네임이_정확히_같은_활동_회원만_나온다() throws Exception {
        person("김댄서");
        person("정지회원", UserStatus.SUSPENDED);
        for (String nickname : List.of("김", "댄서", "정지회원", "없는사람")) {
            as(first, get("/admin/admins/candidate").param("nickname", nickname)).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
        }
        as(first, get("/admin/admins/candidate").param("nickname", " ")).andExpect(status().isBadRequest());
        Person suspended = person("정지둘", UserStatus.SUSPENDED);
        grant(first, suspended).andExpect(status().isNotFound());
    }

    @Test
    void 활동_중인_마지막_관리자는_뺄_수_없고_더_있으면_나도_뺄_수_있다() throws Exception {
        revoke(first, first).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("LAST_SERVICE_ADMIN"));
        // 탈퇴 대기 관리자는 남은 관리자로 세지 않는다
        Person leaving = person("탈퇴대기", UserStatus.WITHDRAWAL_PENDING);
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", leaving.id());
        revoke(first, first).andExpect(status().isConflict());
        revoke(first, leaving).andExpect(status().isNoContent());

        admin("둘째관리자");
        revoke(first, first).andExpect(status().isNoContent());
        as(first, get("/admin/admins")).andExpect(status().isForbidden());
    }

    @Test
    void 두_관리자가_서로를_동시에_빼도_한_명은_남는다() throws Exception {
        Person second = admin("둘째관리자");
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> a = pool.submit(() -> {
                start.await();
                return revoke(first, second).andReturn().getResponse().getStatus();
            });
            Future<Integer> b = pool.submit(() -> {
                start.await();
                return revoke(second, first).andReturn().getResponse().getStatus();
            });
            start.countDown();
            assertThat(List.of(a.get(), b.get())).containsExactlyInAnyOrder(204, 403);
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM service_admins", Long.class)).isEqualTo(1);
    }

    @Test
    void 일_년이_지난_이유만_비우고_기록은_남긴다() {
        Person owner = person("새소유자");
        long club = new Fixtures(jdbc, tx).club("크루", owner.id());
        String insert = """
                INSERT INTO admin_actions (action, admin_user_id, subject_user_id, club_id, previous_user_id, reason, created_at)
                VALUES ('OWNER_RECOVERED', ?, ?, ?, ?, ?, ?)""";
        java.sql.Timestamp now = java.sql.Timestamp.from(clock.instant());
        jdbc.update(insert, first.id(), owner.id(), club, first.id(), "오래된 이유",
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofDays(365))));
        jdbc.update("""
                INSERT INTO club_name_history (club_id, name_before, name_after, actor_user_id, by_admin, reason, created_at)
                VALUES (?, '가', '나', ?, true, '오래된 이유', ?), (?, '나', '다', ?, true, '새 이유', ?)""", club, first.id(),
                java.sql.Timestamp.from(clock.instant().minus(Duration.ofDays(365))), club, first.id(), now);
        jdbc.update(insert, first.id(), owner.id(), club, first.id(), "새 이유", now);

        cleanup.run();

        assertThat(jdbc.queryForList("SELECT reason FROM admin_actions ORDER BY id", String.class))
                .containsExactly(null, "새 이유");
        assertThat(jdbc.queryForList("SELECT reason FROM club_name_history ORDER BY id", String.class))
                .containsExactly(null, "새 이유");
    }

    private ResultActions grant(Person by, Person who) throws Exception {
        return as(by, post("/admin/admins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"userId\":\"" + who.login().userPublicId() + "\"}"));
    }

    private ResultActions revoke(Person by, Person who) throws Exception {
        return as(by, delete("/admin/admins/" + who.login().userPublicId()));
    }

    private Person person(String nickname) {
        return person(nickname, UserStatus.ACTIVE);
    }

    private Person person(String nickname, UserStatus status) {
        TestTokens.Login login = testTokens.login(status, ClientType.APP);
        jdbc.update("UPDATE users SET nickname = ? WHERE public_id = ?", nickname, login.userPublicId());
        return new Person(login, jdbc.queryForObject("SELECT id FROM users WHERE public_id = ?", Long.class, login.userPublicId()));
    }

    private Person admin(String nickname) {
        Person person = person(nickname);
        jdbc.update("INSERT INTO service_admins (user_id) VALUES (?)", person.id());
        return person;
    }

    private ResultActions as(Person who, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + who.login().accessToken()));
    }

    private record Person(TestTokens.Login login, long id) {
    }
}
