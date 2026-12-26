package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.json.JsonMapper;

/**
 * 모은 행사에서 시트에만 있는 칸. 찾거나 견주지 않고 보이기만 하므로 JSON 한 칸에 둔다.
 *
 * @param format      형식 문구 ('올장르 2on2 배틀')
 * @param account     출처 인스타 계정 ('@' 없이)
 * @param area        '서울 동대문구'
 * @param hosts       주최마다 이름과 인스타 프로필
 * @param links       신청 링크들. 하나도 없으면 원본 게시물로 보낸다
 * @param applyVia    신청 방식 ('구글폼' · 'DM 신청' · '신청 없음')
 * @param closesNote  날짜가 아닌 마감 ('입금순 마감')
 * @param closed      날짜는 모르지만 마감됐다
 * @param earlyBirdOn 얼리버드 마지막 날
 */
public record CollectedDetails(@Nullable @Size(max = 100) String format, @Nullable Viewing viewing,
        @Nullable @Pattern(regexp = "[\\w.]{1,30}") String account, @Nullable @Size(max = 50) String area,
        @Nullable @Size(max = 10) List<@NotNull @Valid CollectedHost> hosts,
        @Nullable @Size(max = 40) List<@NotNull @Valid CollectedPrice> prices,
        @Nullable @Size(max = 10) List<@NotNull @Valid CollectedLink> links,
        @Nullable @Size(max = 10) List<@NotNull @Size(max = 30) String> applyVia,
        @Nullable @Size(max = 50) String closesNote, boolean closed, @Nullable LocalDate opensOn,
        @Nullable LocalDate earlyBirdOn, @Nullable @Size(max = 300) String contact) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public CollectedDetails {
        hosts = hosts == null ? List.of() : List.copyOf(hosts);
        prices = prices == null ? List.of() : List.copyOf(prices);
        links = links == null ? List.of() : List.copyOf(links);
        applyVia = applyVia == null ? List.of() : List.copyOf(applyVia);
    }

    public enum Viewing {
        YES, NO, ASK
    }

    public record CollectedHost(@NotNull @Size(min = 1, max = 100) String name,
            @Nullable @Size(max = 300) @Pattern(regexp = EventController.URL) String url) {
    }

    /** 가격 한 줄: 그룹('관람') · 구분('현장예매') · 금액('18,000원' · '문의 필요') */
    public record CollectedPrice(@NotNull @Size(min = 1, max = 100) String group, @Nullable @Size(max = 100) String label,
            @NotNull @Size(min = 1, max = 100) String amount) {
    }

    public record CollectedLink(@NotNull @Size(min = 1, max = 100) String label,
            @NotNull @Size(max = 500) @Pattern(regexp = EventController.URL) String url) {
    }

    /** 목록 카드에 쓰는 칸만 */
    CollectedDetails card() {
        return new CollectedDetails(format, viewing, null, area, null, null, null, applyVia, closesNote, closed, opensOn,
                earlyBirdOn, null);
    }

    private CollectedDetails without(boolean hostsToo, boolean pricesToo) {
        return new CollectedDetails(format, viewing, account, area, hostsToo ? null : hosts, pricesToo ? null : prices,
                links, applyVia, closesNote, closed, opensOn, earlyBirdOn, contact);
    }

    /** 앱에서 고칠 때: 시트의 칸은 남기고, 글로 고친 주최 · 가격은 그 글이 보이게 비운다 */
    static @Nullable CollectedDetails kept(CollectedSource before, CollectedSource after) {
        return before.details() == null ? null : before.details().without(!before.hostName().equals(after.hostName()),
                !Objects.equals(before.priceNote(), after.priceNote()));
    }

    static @Nullable String write(@Nullable CollectedDetails details) {
        return details == null ? null : JSON.writeValueAsString(details);
    }

    static @Nullable CollectedDetails read(@Nullable String json) {
        return json == null ? null : JSON.readValue(json, CollectedDetails.class);
    }
}
