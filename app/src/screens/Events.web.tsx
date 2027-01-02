import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { AREA_OPTIONS, AREAS, EVENT_GENRE_OPTIONS, GENRES } from '../club/codes';
import { useAppliedEvents, useEventList, useEventSearch, useEventWindow, usePastEvents, useScrapped, type AppliedEvent, type EventCard as Event, type EventFilter } from '../event/api';
import { useEventCreation } from '../event/creation';
import { EVENT_KINDS, TAB_KINDS, type EventTab } from '../event/codes';
import { filterOf, tabOf, toggled, withTab, type FilterParams } from '../event/filter';
import { GRID_DAYS, gridStart } from '../event/MonthGrid';
import { closedLast, closedMark } from '../event/display';
import { APPLIED, classGroups } from '../event/sections';
import { daysOf } from '../event/when';
import { addDays, dayLabel, isDate, monthOf, plusMonths, todaySeoul, weekdayName } from '../reservation/seoul';
import type { IconName } from '../ui/kit';
import { Dialog } from '../web/dialog';
import { byClock, clock, fullDay } from '../web/format';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';
import { Page } from '../web/Page';
import { CardsLoading, Empty, EventCard, EventGrid, Failed, SectionHead } from '../web/parts';

const PAGE = 20;
/** 캘린더 칸 하나에 이름을 보이는 행사 수 */
const CELL_EVENTS = 2;

/** 갈래 · 보기 · 달 · 날짜 · 내 행사 · 필터를 모두 주소에 둔다 (새로고침 · 공유 · 뒤로 가기에 남는다) */
type Params = FilterParams & { view?: string; scope?: string; day?: string; q?: string; /** '1'이면 끝난 행사 */ past?: string };

/** 장르 칩 순서 */
const GENRE_ORDER = ['ALL', 'HIPHOP', 'BREAKING', 'LOCKING', 'WAACKING', 'HOUSE', 'POPPING', 'KRUMP', 'VOGUING', 'CHOREOGRAPHY', 'GIRLS_HIPHOP', 'DANCEHALL', 'SOUL', 'TUTTING', 'AFRO'];
const GENRE_OPTIONS = [...EVENT_GENRE_OPTIONS].sort((a, b) => GENRE_ORDER.indexOf(a.value) - GENRE_ORDER.indexOf(b.value));
const setParams = (params: Params) => router.setParams(params);

/** 웹 탐색: 행사와 클래스를 목록과 달력으로 본다. 로그인하지 않아도 본다 */
export default function Events() {
  const me = useMe();
  const params = useLocalSearchParams<Params>();
  const { kinds, genres, areas } = params;
  const tab = tabOf(params);
  const filter = useMemo(() => filterOf({ tab, kinds, genres, areas }), [tab, kinds, genres, areas]);
  const wanted = useMemo(() => withTab(filter, tab), [filter, tab]);
  const setFilter = (next: EventFilter) => setParams({ kinds: next.kinds.join(), genres: next.genres.join(), areas: next.areas.join() });
  const lesson = tab === 'class';
  const what = lesson ? '클래스' : '행사';
  const view = params.view === 'calendar' ? 'calendar' : 'list';
  const past = params.past === '1' && view === 'list';
  const q = past ? '' : (params.q ?? '').trim();
  const creation = useEventCreation();
  const [filtering, setFiltering] = useState(false);
  const [today, setToday] = useState(todaySeoul());
  useFocusEffect(useCallback(() => setToday(todaySeoul()), []));
  const mine = useAppliedEvents(me.data?.status === 'ACTIVE');
  const applied = useMemo(() => new Set(mine.map((e) => e.eventId)), [mine]);
  const scrapped = useScrapped(me.data?.status === 'ACTIVE');
  const total = useEventList(today, wanted, true);
  const count = q || past || total.isPlaceholderData ? undefined : total.data?.pages[0]?.total;
  const filtered = filter.kinds.length + filter.genres.length + filter.areas.length > 0 || !!q;
  const reset = () => setParams({ kinds: '', genres: '', areas: '', q: '' });
  const none = filtered ? (
    <Empty
      title={`조건에 맞는 ${what}가 없어요`}
      action={
        <button className="secondary" type="button" onClick={reset}>
          필터 초기화
        </button>
      }
    >
      필터를 바꿔보세요
    </Empty>
  ) : (
    <Empty title={`아직 ${what}가 없어요`} />
  );

  return (
    <Page title="탐색">
      <div className="sec-head">
        <h1>{`대학 스트릿댄스 ${what}`}</h1>
      </div>
      <div className="viewbar">
        <Segment
          label="행사와 클래스"
          options={[
            { value: 'event', label: '행사' },
            { value: 'class', label: '클래스' },
          ]}
          value={tab}
          onPick={(v) => setParams({ tab: v, kinds: '' })}
        />
        <Segment
          className="view-pick"
          label={`${what} 보기 방식`}
          options={[
            { value: 'list', label: '목록', icon: 'list' },
            { value: 'calendar', label: '달력', icon: 'events' },
          ]}
          value={view}
          onPick={(v) => setParams({ view: v })}
        />
        {/* 휴대폰 너비에서만: 필터를 접어 두고 목록부터 보인다 */}
        <button className="iconbtn filter-toggle" type="button" aria-label="필터" aria-expanded={filtering} onClick={() => setFiltering(!filtering)}>
          <Icon name="filter" size={18} />
        </button>
        {/* 서버가 행사 만들기를 켰을 때만 (파일럿에서는 꺼짐). 못 읽으면 그리지 않는다 */}
        {creation.on ? (
          <button className="primary register" type="button" aria-label="행사나 클래스 등록" onClick={() => (me.data ? router.push('/events/new') : loginThenReturn('/events/new'))}>
            <Icon name="plus" />
            <span>등록하기</span>
          </button>
        ) : null}
      </div>
      <div className="explore-layout">
      <section className={filtering || filtered ? 'filter filterside open' : 'filter filterside'} aria-label="필터">
        <FilterRow label={lesson ? '구분' : '형태'}>
          <Chip on={!filter.kinds.length} onPick={() => setFilter({ ...filter, kinds: [] })}>
            전체
          </Chip>
          {TAB_KINDS[tab].map((k) => (
            <Chip key={k} on={filter.kinds.includes(k)} onPick={() => setFilter({ ...filter, kinds: toggled(filter.kinds, k) })}>
              {EVENT_KINDS[k]}
            </Chip>
          ))}
        </FilterRow>
        <FilterRow label="장르">
          {GENRE_OPTIONS.map((g) => (
            <Chip key={g.value} on={filter.genres.includes(g.value)} onPick={() => setFilter({ ...filter, genres: toggled(filter.genres, g.value) })}>
              {g.label}
            </Chip>
          ))}
        </FilterRow>
        <FilterRow label="지역">
          {AREA_OPTIONS.map((a) => (
            <Chip key={a.value} on={filter.areas.includes(a.value)} onPick={() => setFilter({ ...filter, areas: toggled(filter.areas, a.value) })}>
              {a.label}
            </Chip>
          ))}
        </FilterRow>
        <div className="filter-foot">
          <span aria-live="polite">{count == null ? '' : `${filtered ? '조건에 맞는' : '다가오는'} ${what} ${count}개`}</span>
          {filtered ? (
            <button className="textbtn" type="button" onClick={reset}>
              필터 초기화
            </button>
          ) : null}
        </div>
        {filter.genres.length ? (
          <p className="filter-note">
            {`올장르 ${what}도 함께 보여요`}
            <button className="textbtn" type="button" onClick={() => setFilter({ ...filter, genres: [] })}>
              장르 필터 지우기
            </button>
          </p>
        ) : null}
      </section>
      <div className="explore-main">
        {filtered ? (
          <div className="chips selected-chips" aria-label="선택한 필터">
            {q ? (
              <button className="chip" type="button" aria-pressed={true} aria-label={`검색어 ${q} 지우기`} onClick={() => setParams({ q: '' })}>
                {q}
                <Icon name="close" size={16} />
              </button>
            ) : null}
            {filter.kinds.map((k) => (
              <button key={k} className="chip" type="button" aria-pressed={true} aria-label={`${EVENT_KINDS[k]} 필터 해제`} onClick={() => setFilter({ ...filter, kinds: toggled(filter.kinds, k) })}>
                {EVENT_KINDS[k]}
                <Icon name="close" size={16} />
              </button>
            ))}
            {filter.genres.map((g) => (
              <button key={g} className="chip" type="button" aria-pressed={true} aria-label={`${GENRES[g]} 필터 해제`} onClick={() => setFilter({ ...filter, genres: toggled(filter.genres, g) })}>
                {GENRES[g]}
                <Icon name="close" size={16} />
              </button>
            ))}
            {filter.areas.map((a) => (
              <button key={a} className="chip" type="button" aria-pressed={true} aria-label={`${AREAS[a].label} 필터 해제`} onClick={() => setFilter({ ...filter, areas: toggled(filter.areas, a) })}>
                {AREAS[a].label}
                <Icon name="close" size={16} />
              </button>
            ))}
          </div>
        ) : null}
        {past ? (
          <Past key={`${tab}/${kinds}/${genres}/${areas}`} what={what} filter={wanted} applied={applied} scrapped={scrapped} none={filtered ? none : undefined} />
        ) : view === 'list' ? (
          <List key={`${tab}/${kinds}/${genres}/${areas}/${q}`} today={today} tab={tab} filter={wanted} applied={applied} scrapped={scrapped} none={none} q={q} />
        ) : (
          <Calendar today={today} tab={tab} filter={wanted} applied={applied} mine={mine} loggedIn={!!me.data} day={isDate(params.day) ? params.day : today} mineOnly={params.scope === 'mine' && !!me.data} q={q} />
        )}
      </div>
      </div>
    </Page>
  );
}

function FilterRow({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="filter-row" role="group" aria-label={label}>
      <div className="filter-label">{label}</div>
      <div className="chips">{children}</div>
    </div>
  );
}

function Chip({ on, onPick, children }: { on: boolean; onPick: () => void; children: ReactNode }) {
  return (
    <button className="chip" type="button" aria-pressed={on} onClick={onPick}>
      <Icon name="check" size={16} />
      {children}
    </button>
  );
}

/** 둘 중 하나 고르기. 방향키로도 바꾼다 */
function Segment<T extends string>({ label, className = '', options, value, onPick }: { label: string; className?: string; options: { value: T; label: string; icon?: IconName }[]; value: T; onPick: (value: T) => void }) {
  const move = (e: KeyboardEvent<HTMLDivElement>) => {
    const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
    if (!step) return;
    e.preventDefault();
    const next = (options.findIndex((o) => o.value === value) + step + options.length) % options.length;
    onPick(options[next].value);
    (e.currentTarget.children[next] as HTMLElement).focus();
  };
  return (
    <div className={`segment ${className}`} role="radiogroup" aria-label={label} onKeyDown={move}>
      {options.map((o) => (
        <button key={o.value} type="button" role="radio" aria-checked={o.value === value} tabIndex={o.value === value ? 0 : -1} onClick={() => onPick(o.value)}>
          {o.icon ? <Icon name={o.icon} size={18} /> : null}
          {o.label}
        </button>
      ))}
    </div>
  );
}

/** 끝난 행사: 최근에 끝난 순. 스크랩과 신청 표시는 그대로 보인다 */
function Past({ what, filter, applied, scrapped, none }: { what: string; filter: EventFilter; applied: Set<string>; scrapped: Set<string>; none?: ReactNode }) {
  const [shown, setShown] = useState(PAGE);
  const list = usePastEvents(filter);
  const items = list.data?.items ?? [];
  return (
    <>
      <SectionHead title={`지난 ${what}`}>
        <button className="textbtn" type="button" onClick={() => setParams({ past: '' })}>
          {`다가오는 ${what} 보기`}
        </button>
      </SectionHead>
      {list.isPending ? (
        <CardsLoading what={`${what}를`} />
      ) : !list.data ? (
        <Failed title={`지난 ${what}를 불러오지 못했어요`} error={list.error} onRetry={() => void list.refetch()} />
      ) : !items.length ? (
        (none ?? <Empty title={`아직 지난 ${what}가 없어요`} />)
      ) : (
        <>
          <EventGrid busy={list.isPlaceholderData}>
            {items.slice(0, shown).map((e) => (
              <EventCard key={e.eventId} event={e} applied={applied.has(e.eventId)} scrapped={scrapped.has(e.eventId)} />
            ))}
          </EventGrid>
          <div className="loadmore">
            <span aria-live="polite">{items.length > shown ? `지난 ${what} ${items.length}개 중 ${shown}개를 보여줘요` : list.data.truncated ? `최근에 끝난 ${what} ${items.length}개까지 보여줘요` : `마지막 ${what}예요`}</span>
            {items.length > shown ? (
              <button className="secondary" type="button" onClick={() => setShown((n) => n + PAGE)}>
                더보기
              </button>
            ) : null}
          </div>
        </>
      )}
    </>
  );
}

type Part = { today: string; filter: EventFilter; applied: Set<string> };

function List({ today, tab, filter, applied, scrapped, none, q }: Part & { tab: EventTab; scrapped: Set<string>; none: ReactNode; q: string }) {
  const [shown, setShown] = useState(PAGE);
  const list = useEventList(today, filter, !q);
  const search = useEventSearch(q);
  // 창 경계를 걸친 행사는 두 창에 모두 온다
  const listed = useMemo(() => [...new Map((list.data?.pages.flatMap((p) => p.items) ?? []).map((e) => [e.eventId, e])).values()], [list.data]);
  const items = useMemo(() => {
    if (!q) return listed;
    const genreOk = (e: Event) => !filter.genres.length || e.genres.some((g) => filter.genres.includes(g)) || (!filter.genres.includes('ALL') && e.genres.includes('ALL'));
    const areaOk = (e: Event) => !filter.areas.length || filter.areas.some((a) => (AREAS[a].regions as readonly string[]).includes(e.region));
    return (search.data?.items ?? [])
      .filter((e) => e.kinds.some((k) => filter.kinds.includes(k)) && genreOk(e) && areaOk(e))
      .sort((a, b) => Date.parse(a.startsAt) - Date.parse(b.startsAt));
  }, [q, listed, search.data, filter]);
  const { hasNextPage, isFetching, isError, fetchNextPage } = list;
  // 서버는 한 달씩 주므로 보여줄 만큼 찰 때까지 이어 부른다. 클래스는 묶음 순서 때문에 끝까지 불러온다
  const short = !q && (tab === 'class' || items.length < shown) && hasNextPage && !isFetching && !isError;
  useEffect(() => {
    if (short) void fetchNextPage();
  }, [short, fetchNextPage]);

  const what = tab === 'class' ? '클래스' : '행사';
  if (q ? search.isPending : list.isPending) return <CardsLoading what={`${what}를`} />;
  if (q && search.isError && !search.data) return <Failed title={`${what}를 불러오지 못했어요`} error={search.error} onRetry={() => void search.refetch()} />;
  if (!q && isError && !items.length) return <Failed title={`${what}를 불러오지 못했어요`} error={list.error} onRetry={() => void list.refetch()} />;
  const toPast = q ? null : (
    <button className="textbtn" type="button" onClick={() => setParams({ past: '1' })}>
      {`지난 ${what} 보기`}
    </button>
  );
  if (!items.length)
    return !q && hasNextPage ? (
      <CardsLoading what={`${what}를`} />
    ) : (
      <>
        {none}
        <div className="loadmore">{toPast}</div>
      </>
    );
  // 목록 스크랩은 한 것만 표시하고 켜고 끄기는 상세에서만 (parts의 EventCard)
  const card = (e: Event, i: number, as: 'h2' | 'h3' = 'h2') => (
    <EventCard key={e.eventId} as={as} event={e} applied={applied.has(e.eventId)} scrapped={scrapped.has(e.eventId)} eager={i < 3} />
  );
  const total = q || tab === 'class' ? items.length : Math.max(list.data?.pages[0]?.total ?? 0, items.length);
  const seen = Math.min(shown, items.length);
  const more = items.length > shown || (!q && hasNextPage);
  const loadMore = (
    <div className="loadmore">
      <span aria-live="polite">{more ? `${what} ${total}개 중 ${seen}개를 보여줘요` : `마지막 ${what}예요`}</span>
      {more ? (
        <button className="secondary" type="button" disabled={isFetching} onClick={() => (!q && isError ? void fetchNextPage() : setShown((n) => n + PAGE))}>
          {!q && isError ? '다시 불러오기' : '더보기'}
        </button>
      ) : (
        toPast
      )}
    </div>
  );
  if (tab === 'class') {
    let left = shown;
    const groups = classGroups(items)
      .map((g) => {
        const data = g.data.slice(0, Math.max(left, 0));
        left -= data.length;
        return { ...g, data };
      })
      .filter((g) => g.data.length);
    return (
      <>
        {groups.map((g) => (
          <section key={g.title} className="class-group">
            <SectionHead title={g.title} />
            <EventGrid busy={list.isPlaceholderData}>{g.data.map((e, i) => card(e, i, 'h3'))}</EventGrid>
          </section>
        ))}
        {loadMore}
      </>
    );
  }
  return (
    <>
      <EventGrid busy={list.isPlaceholderData}>{items.slice(0, shown).map((e, i) => card(e, i))}</EventGrid>
      {loadMore}
    </>
  );
}

/** 달력. '내 일정만 보기'는 신청한 행사와 클래스만 (매주 하는 수업은 요일마다) */
function Calendar({ today, tab, filter, applied, mine, loggedIn, day, mineOnly, q }: Part & { tab: EventTab; mine: AppliedEvent[]; loggedIn: boolean; day: string; mineOnly: boolean; q: string }) {
  const what = tab === 'class' ? '클래스' : '행사';
  // 내 일정에는 행사와 클래스가 함께 있다
  const noun = mineOnly ? '일정' : what;
  const search = useEventSearch(q);
  const month = monthOf(day);
  const from = gridStart(month);
  const events = useEventWindow(from, GRID_DAYS, filter);
  const past = useAppliedEvents(mineOnly, 'PAST');
  const grid = useRef<HTMLDivElement>(null);
  const keyboard = useRef(false);
  // 넓은 화면은 누른 날의 행사를 창으로, 폰 너비는 달력 아래 목록으로 본다
  const [opened, setOpened] = useState(false);
  // 다른 화면으로 가면 닫는다 (창은 모든 화면 위에 뜬다)
  useFocusEffect(useCallback(() => () => setOpened(false), []));
  const next = plusMonths(month, 1);
  const days = Array.from({ length: GRID_DAYS }, (_, i) => addDays(from, i)).slice(0, addDays(from, GRID_DAYS - 7) < next ? GRID_DAYS : GRID_DAYS - 7);

  const byDay = useMemo(() => {
    const map = new Map<string, AppliedEvent[]>();
    const found = q ? new Set((search.data?.items ?? []).map((e) => e.eventId)) : undefined;
    const shown = (mineOnly ? [...mine, ...past] : (events.data?.items ?? [])).filter((e) => !found || found.has(e.eventId));
    for (const event of shown) {
      for (const d of daysOf(event, from, addDays(from, GRID_DAYS))) map.set(d, [...(map.get(d) ?? []), event]);
    }
    for (const list of map.values()) list.sort((a, b) => closedLast(a, b) || byClock(a, b));
    return map;
  }, [events.data, from, mine, mineOnly, past, q, search.data]);

  const pick = (to: string) => setParams({ day: to });
  const goMonth = (to: string) => pick(monthOf(today) === to ? today : to);
  // 방향키로 옮긴 날짜로 포커스가 따라간다 (달이 바뀌어도)
  useEffect(() => {
    if (!keyboard.current) return;
    keyboard.current = false;
    grid.current?.querySelector<HTMLElement>(`[data-day="${day}"]`)?.focus();
  }, [day]);
  const move = (e: KeyboardEvent<HTMLDivElement>) => {
    const step = { ArrowRight: 1, ArrowLeft: -1, ArrowDown: 7, ArrowUp: -7 }[e.key];
    if (!step) return;
    e.preventDefault();
    keyboard.current = true;
    pick(addDays(day, step));
  };

  const broken = events.isError && !events.data ? events : q && search.isError && !search.data ? search : undefined;
  if (broken) return <Failed title={`${what}를 불러오지 못했어요`} error={broken.error} onRetry={() => void broken.refetch()} />;
  const isMine = (e: { eventId: string }) => mineOnly || applied.has(e.eventId);
  const settled = (mineOnly || (!!events.data && !events.isPlaceholderData)) && (!q || (!!search.data && !search.isPlaceholderData));
  const here = byDay.get(day) ?? [];
  const [year, m] = month.split('-').map(Number);
  const dayEvents = (
    <div aria-live="polite">
      {here.map((e) => (
        <div key={e.eventId} className="list-row">
          <span className="row-ic">
            <Icon name="events" />
          </span>
          <div className="row-main">
            <b>{e.title}</b>
            <span>{[clock(e) ?? '시간 미정', e.placeName, e.status === 'CANCELED' ? '취소됨' : isMine(e) ? APPLIED.label : closedMark(e)?.label].filter(Boolean).join(', ')}</span>
          </div>
          <Go className="smallbtn" href={`/events/${e.eventId}`} aria-label={`${e.title} 자세히 보기`}>
            자세히
          </Go>
        </div>
      ))}
      {here.length ? null : <p className="meta">{!settled ? '불러오고 있어요' : mineOnly ? '신청한 일정이 없어요' : `등록된 ${what}가 없어요`}</p>}
    </div>
  );
  return (
    <>
      <div className="cal-head">
        <h2 aria-live="polite">{`${year}년 ${m}월`}</h2>
        <button className="iconbtn" type="button" aria-label="이전 달" onClick={() => goMonth(plusMonths(month, -1))}>
          <Icon name="back" />
        </button>
        <button className="iconbtn" type="button" aria-label="다음 달" onClick={() => goMonth(next)}>
          <Icon name="next" />
        </button>
        {day === today ? null : (
          <button className="smallbtn" type="button" onClick={() => pick(today)}>
            오늘로 돌아오기
          </button>
        )}
        {loggedIn ? (
          <button className="mine-only" type="button" role="switch" aria-checked={mineOnly} onClick={() => setParams({ scope: mineOnly ? 'all' : 'mine' })}>
            내 일정만 보기
            <span aria-hidden />
          </button>
        ) : null}
      </div>
      <div ref={grid} className="cal-grid" role="group" aria-label={`${year}년 ${m}월 ${noun} 달력`} aria-busy={!settled} onKeyDown={move}>
        {[7, 1, 2, 3, 4, 5, 6].map((d) => (
          <div key={d} className="cal-dow" aria-hidden>
            {weekdayName(d)}
          </div>
        ))}
        {days.map((d) => {
          const list = byDay.get(d) ?? [];
          const dotted = list.some(isMine);
          return (
            <button
              key={d}
              type="button"
              data-day={d}
              className={monthOf(d) === month ? 'cal-day' : 'cal-day out'}
              aria-pressed={d === day}
              aria-current={d === today ? 'date' : undefined}
              aria-label={`${fullDay(d)}, ${noun} ${list.length}개${dotted ? `, 신청한 ${noun} 있음` : ''}`}
              tabIndex={d === day ? 0 : -1}
              onClick={() => {
                pick(d);
                setOpened(window.matchMedia('(min-width: 768px)').matches);
              }}
            >
              <span className="cal-num">
                {Number(d.slice(8))}
                {dotted ? <span className="applied-dot" /> : null}
                {d === today ? <span className="today">오늘</span> : null}
              </span>
              {list.slice(0, CELL_EVENTS).map((e) => (
                <span key={e.eventId} className="cal-ev">
                  {e.title}
                </span>
              ))}
              {list.length > CELL_EVENTS ? <span className="cal-more">{`외 ${list.length - CELL_EVENTS}개`}</span> : null}
              {list.length ? <span className="cal-count">{`${list.length}개`}</span> : null}
            </button>
          );
        })}
      </div>
      {events.data?.truncated ? <p className="notice">{`${what}가 많아 일부만 보여요. 필터로 좁혀 주세요.`}</p> : null}
      <section className="panel day-list">
        <h2>{dayLabel(day)}</h2>
        {dayEvents}
      </section>
      {opened ? (
        <Dialog title={dayLabel(day)} onClose={() => setOpened(false)}>
          <div className="day-events">{dayEvents}</div>
          <button className="secondary" type="button" onClick={() => setOpened(false)}>
            닫기
          </button>
        </Dialog>
      ) : null}
    </>
  );
}
