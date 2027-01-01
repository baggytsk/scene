package scene.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import scene.common.time.SceneTime;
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
 * @param page        행사 화면의 덩어리마다 나눠 둔 칸 ('행사' 탭에서 온 행사만)
 */
public record CollectedDetails(@Nullable @Size(max = 100) String format, @Nullable Viewing viewing,
        @Nullable @Pattern(regexp = "[\\w.]{1,30}") String account, @Nullable @Size(max = 50) String area,
        @Nullable @Size(max = 10) List<@NotNull @Valid CollectedHost> hosts,
        @Nullable @Size(max = 40) List<@NotNull @Valid CollectedPrice> prices,
        @Nullable @Size(max = 10) List<@NotNull @Valid CollectedLink> links,
        @Nullable @Size(max = 10) List<@NotNull @Size(max = 30) String> applyVia,
        @Nullable @Size(max = 50) String closesNote, boolean closed, @Nullable LocalDate opensOn,
        @Nullable LocalDate earlyBirdOn, @Nullable @Size(max = 300) String contact,
        @Nullable @Valid CollectedPage page) {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public CollectedDetails {
        hosts = hosts == null ? List.of() : List.copyOf(hosts);
        prices = prices == null ? List.of() : List.copyOf(prices);
        links = links == null ? List.of() : List.copyOf(links);
        applyVia = applyVia == null ? List.of() : List.copyOf(applyVia);
    }

    /** 나눠 둔 칸이 없는 행사 */
    CollectedDetails(@Nullable String format, @Nullable Viewing viewing, @Nullable String account, @Nullable String area,
            @Nullable List<CollectedHost> hosts, @Nullable List<CollectedPrice> prices, @Nullable List<CollectedLink> links,
            @Nullable List<String> applyVia, @Nullable String closesNote, boolean closed, @Nullable LocalDate opensOn,
            @Nullable LocalDate earlyBirdOn, @Nullable String contact) {
        this(format, viewing, account, area, hosts, prices, links, applyVia, closesNote, closed, opensOn, earlyBirdOn, contact, null);
    }

    public enum Viewing {
        YES, NO, ASK
    }

    public record CollectedHost(@NotNull @Size(min = 1, max = 100) String name,
            @Nullable @Size(max = 300) @Pattern(regexp = EventController.URL) String url) {
    }

    /** 가격 한 줄: 그룹('관람') · 구분('현장예매') · 금액('18,000원' · '문의 필요') */
    public record CollectedPrice(@NotNull @Size(min = 1, max = 100) String group, @Nullable @Size(max = 100) String label,
            @NotNull @Size(min = 1, max = 100) String amount, @Nullable @Valid CollectedSale sale) {

        CollectedPrice(String group, @Nullable String label, String amount) {
            this(group, label, amount, null);
        }

        private CollectedPrice card() {
            return sale == null ? this : new CollectedPrice(group, label, amount, new CollectedSale(sale.won(), null, sale.opensOn(),
                    sale.closesOn(), sale.closesAt(), sale.state(), sale.onsite(), null, null, false));
        }
    }

    public enum SaleState {
        SOLD_OUT, CLOSED, NOT_SOLD
    }

    /**
     * 가격 한 줄을 언제 어디서 사나. 지금 되는지는 날짜와 {@code state}로 화면이 정한다.
     *
     * @param won       금액이 숫자일 때 (무료는 0)
     * @param condition '1부+2부 통합, 음료 1잔 포함'
     * @param closesOn  신청할 수 있는 마지막 날
     * @param closesAt  마감 시각 '18:00' (없으면 그날까지)
     * @param state     날짜로 알 수 없는 상태
     * @param onsite    현장에서 산다
     * @param via       '구글폼' · 'DM'
     * @param pickDate  들을 날짜를 고르는 가격 (원데이)
     */
    public record CollectedSale(@Nullable Integer won, @Nullable @Size(max = 200) String condition, @Nullable LocalDate opensOn,
            @Nullable LocalDate closesOn, @Nullable @Pattern(regexp = "\\d\\d:\\d\\d") String closesAt, @Nullable SaleState state,
            boolean onsite, @Nullable @Size(max = 30) String via,
            @Nullable @Size(max = 500) @Pattern(regexp = EventController.URL) String url, boolean pickDate) {
    }

    /** 참가 자격을 어떤 눈으로 볼지. 화면의 색만 정한다 */
    public enum Qualify {
        NONE, RECOMMENDED, MAJOR, GENRE, TEAM, AGE, FIRST_COME
    }

    /**
     * @param mainKind  대표 유형 (시트에 먼저 적은 것)
     * @param dates     행사가 열리는 날 모두
     * @param entry     '참가 접수 13:00 - 14:00'
     * @param placeNote '정확한 장소는 신청 후 안내'
     * @param qualify   원본에 자격이 없다고 확인했으면 NONE 하나, 아직 모르면 빈 목록
     */
    public record CollectedPage(@Nullable EventKind mainKind, @Nullable @Size(max = 60) List<@NotNull LocalDate> dates,
            @Nullable @Size(max = 100) String entry, @Nullable @Size(max = 200) String placeNote,
            @Nullable @Size(max = 7) List<@NotNull Qualify> qualify, @Nullable @Size(max = 5000) String intro,
            @Nullable @Size(max = 5000) String rule, @Nullable @Size(max = 5000) String timetable,
            @Nullable @Size(max = 3000) String prize) {

        public CollectedPage {
            dates = dates == null ? List.of() : List.copyOf(dates);
            qualify = qualify == null ? List.of() : List.copyOf(qualify);
        }
    }

    public record CollectedLink(@NotNull @Size(min = 1, max = 100) String label,
            @NotNull @Size(max = 500) @Pattern(regexp = EventController.URL) String url) {
    }

    /** 목록 카드에 쓰는 칸만 */
    CollectedDetails card() {
        return new CollectedDetails(format, viewing, null, area, null,
                page == null ? null : prices.stream().map(CollectedPrice::card).toList(), null, applyVia, closesNote, closed, opensOn,
                earlyBirdOn, null,
                page == null ? null : new CollectedPage(page.mainKind(), page.dates(), null, null, null, null, null, null, null));
    }

    private CollectedDetails without(boolean hostsToo, boolean pricesToo) {
        return new CollectedDetails(format, viewing, account, area, hostsToo ? null : hosts, pricesToo ? null : prices,
                links, applyVia, closesNote, closed, opensOn, earlyBirdOn, contact, page);
    }

    /** 앱에서 고칠 때: 시트의 칸은 남기고, 글로 고친 주최 · 가격은 그 글이 보이게 비운다 */
    static @Nullable CollectedDetails kept(CollectedSource before, CollectedSource after) {
        return before.details() == null ? null : before.details().without(!before.hostName().equals(after.hostName()),
                !Objects.equals(before.priceNote(), after.priceNote()));
    }

    /** 앱에서 고친 칸과 어긋나는 나눠 둔 칸을 비운다: 화면은 비어 있으면 고친 글을 보인다 */
    CollectedDetails fitting(EventInput before, EventInput after) {
        if (page == null) {
            return this;
        }
        EventFields a = before.fields();
        EventFields b = after.fields();
        boolean text = Objects.equals(before.description(), after.description());
        boolean days = SceneTime.date(a.startsAt()).equals(SceneTime.date(b.startsAt())) && Objects.equals(before.weekly(), after.weekly());
        boolean place = a.placeName().equals(b.placeName()) && a.address().equals(b.address());
        boolean sale = Objects.equals(before.externalClosesAt(), after.externalClosesAt()) && a.applyMethod() == b.applyMethod()
                && Objects.equals(a.externalUrl(), b.externalUrl()) && a.onsiteAlso() == b.onsiteAlso();
        CollectedPage fit = new CollectedPage(after.kinds().contains(page.mainKind()) ? page.mainKind() : null,
                days ? page.dates() : null, page.entry(), place ? page.placeNote() : null,
                Objects.equals(before.eligibility(), after.eligibility()) ? page.qualify() : null, text ? page.intro() : null,
                text ? page.rule() : null, text ? page.timetable() : null, text ? page.prize() : null);
        return new CollectedDetails(format, viewing, account, area, hosts,
                sale ? prices : prices.stream().map(p -> new CollectedPrice(p.group(), p.label(), p.amount())).toList(),
                sale || Objects.equals(a.externalUrl(), b.externalUrl()) ? links : null,
                applyVia, sale ? closesNote : null, sale && closed, sale ? opensOn : null, earlyBirdOn, contact, fit);
    }

    static @Nullable String write(@Nullable CollectedDetails details) {
        return details == null ? null : JSON.writeValueAsString(details);
    }

    static @Nullable CollectedDetails read(@Nullable String json) {
        return json == null ? null : JSON.readValue(json, CollectedDetails.class);
    }
}
