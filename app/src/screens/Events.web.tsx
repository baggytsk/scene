import { router, useFocusEffect, useLocalSearchParams } from 'expo-router';
import { useCallback, useEffect, useMemo, useRef, useState, type KeyboardEvent, type ReactNode } from 'react';
import { loginThenReturn } from '../auth/returnTo';
import { useMe } from '../auth/session';
import { AREA_OPTIONS, GENRE_OPTIONS } from '../club/codes';
import { useAppliedEvents, useEventList, useEventWindow, type EventCard as Event, type EventFilter } from '../event/api';
import { EVENT_KINDS, kindCodes, type EventKind } from '../event/codes';
import { NO_FILTER, filterOf, toggled, type FilterParams } from '../event/filter';
import { GRID_DAYS, gridStart } from '../event/MonthGrid';
import { daysOf } from '../event/when';
import { addDays, dayLabel, isDate, monthOf, plusMonths, todaySeoul, weekdayName } from '../reservation/seoul';
import { byClock, clock, fullDay } from '../web/format';
import { Go } from '../web/Go';
import { Icon, type WebIconName } from '../web/Icon';
import { Page } from '../web/Page';
import { CardsLoading, Empty, EventCard, EventGrid, Failed } from '../web/parts';

const PAGE = 24;
/** 캘린더 칸 하나에 이름을 보이는 행사 수 */
const CELL_EVENTS = 2;

/** 보기 · 달 · 날짜 · 내 행사 · 필터를 모두 주소에 둔다 (새로고침 · 공유 · 뒤로 가기에 남는다) */
type Params = FilterParams & { view?: string; scope?: string; day?: string };
const setParams = (params: Params) => router.setParams(params);

/** 웹 행사 목록 · 캘린더. 로그인하지 않아도 본다 */
export default function Events() {
  const me = useMe();
  const params = useLocalSearchParams<Params>();
  const { kinds, genres, areas } = params;
  const filter = useMemo(() => filterOf({ kinds, genres, areas }), [kinds, genres, areas]);
  const setFilter = (next: EventFilter) => setParams({ kinds: next.kinds.join(), genres: next.genres.join(), areas: next.areas.join() });
  const view = params.view === 'calendar' ? 'calendar' : 'list';
  const [today, setToday] = useState(todaySeoul());
  useFocusEffect(useCallback(() => setToday(todaySeoul()), []));
  const mine = useAppliedEvents(!!me.data);
  const applied = useMemo(() => new Set(mine.map((a) => a.event.eventId)), [mine]);
  const total = useEventList(today, filter, true);
  const count = total.isPlaceholderData ? undefined : total.data?.pages[0]?.total;
  const filtered = filter.kinds.length + filter.genres.length + filter.areas.length > 0;
  const reset = () => setFilter(NO_FILTER);
  const none = filtered ? (
    <Empty
      title="조건에 맞는 행사가 없어요"
      action={
        <button className="secondary" type="button" onClick={reset}>
          필터 초기화
        </button>
      }
    >
      필터를 바꾸거나 초기화해 보세요.
    </Empty>
  ) : (
    <Empty title="아직 행사가 없어요">새 행사를 등록하면 여기에 보여요.</Empty>
  );

  return (
    <Page title="행사">
      <div className="sec-head">
        <h1>대학 스트릿댄스 행사</h1>
      </div>
      <div className="viewbar">
        <Segment
          label="행사 보기 방식"
          options={[
            { value: 'list', label: '목록', icon: 'list' },
            { value: 'calendar', label: '캘린더', icon: 'events' },
          ]}
          value={view}
          onPick={(v) => setParams({ view: v })}
        />
        <button className="primary" type="button" onClick={() => (me.data ? router.push('/events/new') : loginThenReturn('/events/new'))}>
          <Icon name="plus" />
          행사 등록하기
        </button>
      </div>
      <section className="filter" aria-label="행사 필터">
        <FilterRow label="형태">
          <Chip on={!filter.kinds.length} onPick={() => setFilter({ ...filter, kinds: [] })}>
            전체
          </Chip>
          {kindCodes.map((k: EventKind) => (
            <Chip key={k} on={filter.kinds.includes(k)} onPick={() => setFilter({ ...filter, kinds: filter.kinds.includes(k) ? [] : [k] })}>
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
          <span aria-live="polite">{count == null ? '' : `${filtered ? '조건에 맞는 행사' : '다가오는 행사'} ${count}개`}</span>
          {filtered ? (
            <button className="textbtn" type="button" onClick={reset}>
              필터 초기화
            </button>
          ) : null}
        </div>
        {filter.genres.length ? (
          <p className="filter-note">
            장르가 적히지 않은 행사는 나오지 않아요
            <button className="textbtn" type="button" onClick={() => setFilter({ ...filter, genres: [] })}>
              장르 필터 지우기
            </button>
          </p>
        ) : null}
      </section>
      {view === 'list' ? (
        <List key={`${kinds}/${genres}/${areas}`} today={today} filter={filter} applied={applied} none={none} />
      ) : (
        <Calendar today={today} filter={filter} applied={applied} loggedIn={!!me.data} day={isDate(params.day) ? params.day : today} mineOnly={params.scope === 'mine' && !!me.data} />
      )}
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
function Segment<T extends string>({ label, options, value, onPick }: { label: string; options: { value: T; label: string; icon?: WebIconName }[]; value: T; onPick: (value: T) => void }) {
  const move = (e: KeyboardEvent<HTMLDivElement>) => {
    const step = { ArrowRight: 1, ArrowDown: 1, ArrowLeft: -1, ArrowUp: -1 }[e.key];
    if (!step) return;
    e.preventDefault();
    const next = (options.findIndex((o) => o.value === value) + step + options.length) % options.length;
    onPick(options[next].value);
    (e.currentTarget.children[next] as HTMLElement).focus();
  };
  return (
    <div className="segment" role="radiogroup" aria-label={label} onKeyDown={move}>
      {options.map((o) => (
        <button key={o.value} type="button" role="radio" aria-checked={o.value === value} tabIndex={o.value === value ? 0 : -1} onClick={() => onPick(o.value)}>
          {o.icon ? <Icon name={o.icon} size={18} /> : null}
          {o.label}
        </button>
      ))}
    </div>
  );
}

type Part = { today: string; filter: EventFilter; applied: Set<string> };

function List({ today, filter, applied, none }: Part & { none: ReactNode }) {
  const [shown, setShown] = useState(PAGE);
  const list = useEventList(today, filter, true);
  // 창 경계를 걸친 행사는 두 창에 모두 온다
  const items = useMemo(() => [...new Map((list.data?.pages.flatMap((p) => p.items) ?? []).map((e) => [e.eventId, e])).values()], [list.data]);
  const { hasNextPage, isFetching, isError, fetchNextPage } = list;
  // 서버는 한 달씩 주므로 24개가 찰 때까지 이어 부른다
  const short = items.length < shown && hasNextPage && !isFetching && !isError;
  useEffect(() => {
    if (short) void fetchNextPage();
  }, [short, fetchNextPage]);

  if (list.isPending) return <CardsLoading />;
  if (isError && !items.length) return <Failed title="행사를 불러오지 못했어요" error={list.error} onRetry={() => void list.refetch()} />;
  if (!items.length) return hasNextPage ? <CardsLoading /> : none;
  const total = Math.max(list.data?.pages[0]?.total ?? 0, items.length);
  const seen = Math.min(shown, items.length);
  return (
    <>
      <EventGrid busy={list.isPlaceholderData}>
        {items.slice(0, shown).map((e, i) => (
          <EventCard key={e.eventId} as="h2" event={e} applied={applied.has(e.eventId)} eager={i < 3} />
        ))}
      </EventGrid>
      <div className="loadmore">
        <span aria-live="polite">{seen < total ? `행사 ${total}개 중 ${seen}개를 보여줘요` : `행사 ${total}개를 모두 보여줘요`}</span>
        {items.length > shown || hasNextPage ? (
          <button className="secondary" type="button" disabled={isFetching} onClick={() => (isError ? void fetchNextPage() : setShown((n) => n + PAGE))}>
            {isError ? '다시 불러오기' : '행사 더 보기'}
          </button>
        ) : null}
      </div>
    </>
  );
}

function Calendar({ today, filter, applied, loggedIn, day, mineOnly }: Part & { loggedIn: boolean; day: string; mineOnly: boolean }) {
  const month = monthOf(day);
  const from = gridStart(month);
  const events = useEventWindow(from, GRID_DAYS, filter);
  const grid = useRef<HTMLDivElement>(null);
  const keyboard = useRef(false);
  const next = plusMonths(month, 1);
  const days = Array.from({ length: GRID_DAYS }, (_, i) => addDays(from, i)).slice(0, addDays(from, GRID_DAYS - 7) < next ? GRID_DAYS : GRID_DAYS - 7);

  const byDay = useMemo(() => {
    const map = new Map<string, Event[]>();
    for (const event of events.data?.items ?? []) {
      if (mineOnly && !applied.has(event.eventId)) continue;
      for (const d of daysOf(event, from, addDays(from, GRID_DAYS))) map.set(d, [...(map.get(d) ?? []), event]);
    }
    for (const list of map.values()) list.sort(byClock);
    return map;
  }, [events.data, from, mineOnly, applied]);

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

  if (events.isError && !events.data) {
    return <Failed title="행사를 불러오지 못했어요" error={events.error} onRetry={() => void events.refetch()} />;
  }
  const settled = !!events.data && !events.isPlaceholderData;
  const here = byDay.get(day) ?? [];
  const [year, m] = month.split('-').map(Number);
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
        <Segment
          label="행사 범위"
          options={[
            { value: 'all', label: '전체 행사' },
            { value: 'mine', label: '내 행사' },
          ]}
          value={mineOnly ? 'mine' : 'all'}
          onPick={(v) => (v === 'mine' && !loggedIn ? loginThenReturn('/events?view=calendar&scope=mine') : setParams({ scope: v }))}
        />
      </div>
      <div ref={grid} className="cal-grid" role="group" aria-label={`${year}년 ${m}월 행사 캘린더`} aria-busy={!settled} onKeyDown={move}>
        {[1, 2, 3, 4, 5, 6, 7].map((d) => (
          <div key={d} className="cal-dow" aria-hidden>
            {weekdayName(d)}
          </div>
        ))}
        {days.map((d) => {
          const list = byDay.get(d) ?? [];
          const dotted = list.some((e) => applied.has(e.eventId));
          return (
            <button
              key={d}
              type="button"
              data-day={d}
              className={monthOf(d) === month ? 'cal-day' : 'cal-day out'}
              aria-pressed={d === day}
              aria-current={d === today ? 'date' : undefined}
              aria-label={`${fullDay(d)}, 행사 ${list.length}개${dotted ? ', 신청완료한 행사 있음' : ''}`}
              tabIndex={d === day ? 0 : -1}
              onClick={() => pick(d)}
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
      {events.data?.truncated ? <p className="notice">행사가 많아 일부만 보여요. 필터로 좁혀 주세요.</p> : null}
      <section className="panel day-list">
        <h2>{dayLabel(day)}</h2>
        <div aria-live="polite">
          {here.map((e) => (
            <div key={e.eventId} className="list-row">
              <span className="row-ic">
                <Icon name="events" />
              </span>
              <div className="row-main">
                <b>{e.title}</b>
                <span>{[clock(e) ?? '시간 미정', e.placeName, e.status === 'CANCELED' ? '취소됨' : applied.has(e.eventId) ? '신청완료' : undefined].filter(Boolean).join(', ')}</span>
              </div>
              <Go className="smallbtn" href={`/events/${e.eventId}`} aria-label={`${e.title} 행사 보기`}>
                행사 보기
              </Go>
            </div>
          ))}
          {here.length || !settled ? null : <p className="meta">{mineOnly ? '이 날은 신청한 행사가 없어요' : '이 날은 행사가 없어요'}</p>}
        </div>
      </section>
    </>
  );
}
