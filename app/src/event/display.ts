import type { Me } from '../auth/session';
import type { Genre } from '../club/codes';
import { addDays, dayLabel, monthDay, seoulDate, timeLabel, toIso, todaySeoul, weekday } from '../reservation/seoul';
import type { AppliedEvent, EventCard, EventDetail } from './api';
import { EVENT_KINDS, isInstagram, kindsLabel, priceLabel, priceNoteLabel, type EventKind } from './codes';
import { applyStep, applyWord, externalClosed, noApply } from './detail';
import { applyLinks, applyTarget, contactOf, dmOf, hostsOf, originOf } from './sections';
import { WEEKDAY_CODES, weekdayOf, weeklyLabel } from './when';

/**
 * 앱의 행사 상세와 목록이 보일 말과 색. 같은 신청 상태를 배지, 신청 마감 칸, 가격 줄, 하단이 저마다의 역할로 말한다.
 * 가격 줄마다 신청 정보(sale)가 있으면 그것으로 계산하고, 없는 행사는 행사 전체의 마감만 말한다. 웹 상세는 sections.ts를 쓴다
 */

type Details = NonNullable<NonNullable<EventCard['source']>['details']>;
type Price = NonNullable<Details['prices']>[number];
type Sale = NonNullable<Price['sale']>;
type Sold = Price & { sale: Sale };

/** on: 할 수 있음 · hot: 7일 안 · off: 끝남 · mark: 내가 신청함 */
export type Tone = 'on' | 'hot' | 'off' | 'mark';
export type Mark = { label: string; tone: Tone };

const HOT_DAYS = 7;
/** 행사에 딸린 자리라 신청 상태를 셀 때 뺀다 */
const AFTER_PARTY = '뒷풀이';
/** 구분 이름을 줄 이름 앞에 붙이지 않는 것 */
const PLAIN_GROUPS = ['수강료', AFTER_PARTY];
/** 서버가 금액을 모를 때 채우는 글. 금액 자리를 비운다 */
const NO_AMOUNT = '가격 미공개';

const daysTo = (date: string) => Math.round((Date.parse(date) - Date.parse(todaySeoul())) / 86400_000);
const has = <T>(v: T | null | undefined | false | ''): v is T => !!v;

/** 대표 유형. 시트에 먼저 적은 것 */
export const mainKind = (e: { kinds: EventKind[]; source?: EventCard['source'] }): EventKind => e.source?.details?.page?.mainKind ?? e.kinds[0];
const isLesson = (kind: EventKind) => kind === 'CLASS' || kind === 'WORKSHOP';

// ── 가격 줄 ──

function closedNow({ sale }: Sold): boolean {
  if (sale.state === 'CLOSED') return true;
  if (!sale.closesOn) return false;
  if (!sale.closesAt) return sale.closesOn < todaySeoul();
  const [h, m] = sale.closesAt.split(':').map(Number);
  return Date.parse(toIso(sale.closesOn, h, m)) <= Date.now();
}

const notYet = ({ sale }: Sold) => !!sale.opensOn && daysTo(sale.opensOn) > 0;
const free = (p: Sold) => p.sale.won === 0;

/** ok: 지금 됨 · later: 시작 전 · no: 끝남 */
type State = { text: string; tone: 'ok' | 'later' | 'no' };

function stateOf(p: Sold): State {
  if (p.sale.state === 'SOLD_OUT') return { text: '전석 매진', tone: 'no' };
  if (closedNow(p)) return { text: '신청 마감', tone: 'no' };
  if (notYet(p)) return { text: `${monthDay(p.sale.opensOn!)}부터`, tone: 'later' };
  if (p.sale.via === '신청 없음') return { text: '신청 없음', tone: 'ok' };
  if (p.sale.onsite) return { text: p.group === '참가' ? '현장 참가 가능' : p.group === '관람' || p.group === '입장' ? '현장 예매 가능' : '현장 신청 가능', tone: 'ok' };
  return { text: p.group === '관람' && !free(p) ? '예매 가능' : '신청 가능', tone: 'ok' };
}

/** 줄마다 신청 정보가 있는 가격들. 하나라도 없으면 undefined (예전 시트, 앱에서 신청 정보를 고친 행사) */
function soldOf(e: { source?: EventCard['source'] }): Sold[] | undefined {
  const prices = e.source?.details?.prices;
  return prices?.length && prices.every((p): p is Sold => !!p.sale) ? prices : undefined;
}

type Plan = {
  /** 지금 되는 사전 신청 */
  ahead: Sold[];
  /** 지금 되는 현장. 같은 구분의 사전 신청이 끝났을 때만 */
  site?: Sold;
  /** 뒷풀이와 팔지 않는 줄을 뺀 것 */
  main: Sold[];
  groups: string[];
  /** 팔지 않는 현장 판매가 있나 */
  noSite: boolean;
  /** 지금 되는 관람 */
  watch?: Sold;
};

function planOf(all: Sold[]): Plan {
  const main = all.filter((p) => p.group !== AFTER_PARTY && p.sale.state !== 'NOT_SOLD');
  const open = main.filter((p) => stateOf(p).tone === 'ok');
  const ahead = open.filter((p) => !p.sale.onsite);
  return {
    main,
    ahead,
    site: open.find((p) => p.sale.onsite && !ahead.some((q) => q.group === p.group)),
    groups: [...new Set(main.map((p) => p.group))],
    noSite: all.some((p) => p.sale.state === 'NOT_SOLD'),
    watch: ahead.find((p) => p.group === '관람'),
  };
}

/** '2차', 여러 구분이면 '참가'. 하나뿐이면 비운다 */
const shortName = (p: Sold, plan: Plan) => /^\d+차/.exec(p.label ?? '')?.[0] ?? (plan.groups.length > 1 ? p.group : '');
const withName = (name: string, text: string) => (name ? `${name} ${text}` : text);

const due = (name: string, left: number): Mark => ({ label: left <= 0 ? `오늘 ${withName(name, '신청 마감')}` : `${withName(name, '신청 마감')} D-${left}`, tone: left <= HOT_DAYS ? 'hot' : 'on' });
const soonest = (list: Sold[]) => list.filter((p) => p.sale.closesOn).sort((a, b) => a.sale.closesOn!.localeCompare(b.sale.closesOn!))[0];
/** 모두 시작 전일 때 가장 먼저 여는 날 */
const firstOpen = (plan: Plan) =>
  plan.ahead.length || plan.site
    ? undefined
    : plan.main
        .filter((p) => stateOf(p).tone === 'later')
        .map((p) => p.sale.opensOn!)
        .sort()[0];

// ── 배지 ──

type Carded = Pick<EventCard, 'status' | 'kinds' | 'source' | 'oneDay' | 'paid'> & { onsiteAlso: boolean; closesAt?: string; applyClosed: boolean; over: boolean };

const cardOf = (e: EventDetail | EventCard): Carded =>
  'lastEndsAt' in e
    ? { ...e, closesAt: e.applyMethod === 'EXTERNAL' ? e.externalClosesAt : e.apply?.closesAt, applyClosed: ['EXTERNAL_CLOSED', 'CLOSED', 'FULL'].includes(applyStep(e)), over: Date.parse(e.lastEndsAt) <= Date.now() }
    : { ...e, onsiteAlso: !!e.source?.details?.applyVia?.includes('현장 신청'), applyClosed: e.applyClosed || (!!e.closesAt && Date.parse(e.closesAt) <= Date.now()), over: !e.weekly && Date.parse(e.endsAt) <= Date.now() };

/** 마감일. 0시 마감은 그 전날까지다 */
const lastDay = (iso: string) => seoulDate(new Date(Date.parse(iso) - 1).toISOString());
const soldOut = (d: Details | undefined) => /매진/.test(d?.closesNote ?? '');

/** 앞에서 두 개까지. 취소와 지난 행사는 그것만 */
export function marksOf(event: EventDetail | EventCard, applied = false): Mark[] {
  const e = cardOf(event);
  if (e.status === 'CANCELED') return [{ label: '취소된 행사', tone: 'off' }];
  if (e.over) return [{ label: `지난 ${EVENT_KINDS[mainKind(e)]}`, tone: 'off' }];
  const marks: (Mark | undefined)[] = [applied ? { label: '신청했어요', tone: 'mark' } : undefined];
  const on = (label: string): Mark => ({ label, tone: 'on' });
  const sold = soldOf(e);
  if (sold) {
    const plan = planOf(sold);
    const opens = firstOpen(plan);
    const last = soonest(plan.ahead);
    if (opens) marks.push(on(`${monthDay(opens)}부터 신청`));
    else if (!plan.ahead.length && !plan.site) marks.push({ label: plan.main.some((p) => p.sale.state === 'SOLD_OUT') ? '전석 매진' : '신청 마감', tone: 'off' });
    if (last) marks.push(due(shortName(last, plan), daysTo(last.sale.closesOn!)));
    if (plan.site) marks.push(on(stateOf(plan.site).text));
    if (isLesson(mainKind(e)) && plan.ahead.some((p) => p.label?.includes('원데이'))) marks.push(on('원데이 신청 가능'));
    if (plan.groups.length === 1 && plan.main.every(free)) marks.push(on('무료'));
    if (plan.groups.length > 1 && plan.watch) marks.push(on(free(plan.watch) ? '관람 무료' : '관람 예매 가능'));
  } else {
    const d = e.source?.details;
    if (e.applyClosed) marks.push({ label: soldOut(d) ? '전석 매진' : '신청 마감', tone: 'off' });
    else if (d?.opensOn && daysTo(d.opensOn) > 0) marks.push(on(`${monthDay(d.opensOn)}부터 ${applyWord(e)}`));
    else if (e.closesAt) marks.push(due('', daysTo(lastDay(e.closesAt))));
    if (e.applyClosed && e.onsiteAlso) marks.push(on(`현장 ${applyWord(e)} 가능`));
    if (!e.applyClosed && e.oneDay === true) marks.push(on('원데이 신청 가능'));
    if (!e.paid) marks.push(on('무료'));
    if (d?.viewing === 'YES') marks.push(on('관람 가능'));
  }
  return marks.filter(has).slice(0, 2);
}

/** 달력에서 고른 날의 줄: 더는 신청할 수 없을 때만 '신청 마감'이나 '전석 매진'. 현장이 남았거나 끝난 행사에는 없다 */
export function closedMark(e: AppliedEvent): Mark | undefined {
  if (!('region' in e) || e.status === 'CANCELED' || cardOf(e).over) return undefined;
  const marks = marksOf(e);
  return marks.some((m) => m.label.startsWith('현장 ')) ? undefined : marks.find((m) => m.tone === 'off');
}

/** 같은 날에는 더는 신청할 수 없는 행사를 뒤로 */
export const closedLast = (a: AppliedEvent, b: AppliedEvent) => Number(!!closedMark(a)) - Number(!!closedMark(b));
/** 목록 순서: 날짜, 더는 신청할 수 없나, 시각 (서버와 같다) */
export const byDate = (a: AppliedEvent, b: AppliedEvent) => seoulDate(a.startsAt).localeCompare(seoulDate(b.startsAt)) || closedLast(a, b) || Date.parse(a.startsAt) - Date.parse(b.startsAt);

// ── 날짜와 장소 ──

/** 날짜 칸 두 줄 */
export function whenOf(e: EventDetail): { main: string; more?: string } {
  const page = e.source?.details?.page;
  const first = seoulDate(e.startsAt);
  const known = e.source?.timeKnown;
  const year = first.slice(0, 4) === todaySeoul().slice(0, 4) ? '' : `${first.slice(0, 4)}년 `;
  const until = known === 'START_ONLY' || (e.weekly && !known && timeLabel(e.endsAt) === '00:00') ? '' : ` - ${timeLabel(e.endsAt)}`;
  const time = known === 'DATE_ONLY' ? ', 시간 미정' : ` ${timeLabel(e.startsAt)}${until}`;
  const dates = page?.dates ?? [];
  if (dates.length > 1) {
    const list = `${dates.map((d, i) => (i && d.slice(0, 7) === dates[i - 1].slice(0, 7) ? `${Number(d.slice(8))}일` : monthDay(d))).join(', ')} (총 ${dates.length}회)`;
    if (!e.weekly) return { main: `${year}${dates.length === 2 ? dates.map(dayLabel).join(', ') : `${monthDay(dates[0])} - ${monthDay(dates[dates.length - 1])}`}${time}`, more: page?.entry };
    const days = WEEKDAY_CODES.filter((code) => dates.some((d) => weekdayOf(d) === code));
    // 한 주라도 건너뛰면 '매주'라고 하지 않는다
    const every = dates.every((d, i) => i < days.length || addDays(dates[i - days.length], 7) === d);
    return { main: `${every ? weeklyLabel(days) : weeklyLabel(days).replace('매주 ', '')}${time}`, more: [year + list, page?.entry].filter(has).join(', ') };
  }
  if (e.weekly) return { main: `${weeklyLabel(e.weekly.days)}${time}`, more: `${year}${monthDay(first)}부터${e.weekly.until ? ` ${monthDay(e.weekly.until)}까지` : ''}` };
  // 자정을 넘기는 파티는 시작한 날로, 며칠 이어지는 행사는 끝나는 날까지
  const last = lastDay(e.endsAt);
  const long = known !== 'START_ONLY' && known !== 'DATE_ONLY' && Date.parse(e.endsAt) - Date.parse(e.startsAt) > 86400_000;
  return { main: long ? `${year}${dayLabel(first)} ${timeLabel(e.startsAt)} - ${dayLabel(last)} ${timeLabel(e.endsAt)}` : `${year}${dayLabel(first)}${time}`, more: page?.entry };
}

/** 장소 칸과 복사할 글. 주소를 모르면 지역과 장소명을 복사한다 */
export function placeOf(e: EventDetail, region: string): { main: string; more?: string; copy: string } {
  const d = e.source?.details;
  const area = d?.area ?? region;
  const main = e.placeName.startsWith(`${area.slice(0, 2)} `) ? e.placeName : `${area}, ${e.placeName}`;
  const address = e.address && e.address !== area ? e.address : undefined;
  return { main, more: address ?? d?.page?.placeNote, copy: address ?? main.replace(', ', ' ') };
}

// ── 신청 마감 칸 ──

/** left: D-n을 붙일 날 수 · closed: 빨간 글 · sub: 아래 작은 글 */
export type Closing = { text: string; left?: number; closed?: boolean; sub?: boolean };

/** 알릴 것이 없거나 끝난 행사면 빈 목록 */
export function closingLines(e: EventDetail): Closing[] {
  if (e.status === 'CANCELED' || Date.parse(e.lastEndsAt) <= Date.now()) return [];
  const sold = soldOf(e);
  if (!sold) return wholeClosing(e);
  const plan = planOf(sold);
  const lines = new Map<string, Closing>();
  for (const p of plan.main) {
    const state = stateOf(p);
    if (p.sale.onsite || !p.sale.closesOn || state.tone === 'no') continue;
    const text = withName(shortName(p, plan), `${dayLabel(p.sale.closesOn)}${p.sale.closesAt ? ` ${p.sale.closesAt}` : '까지'}`);
    if (!lines.has(text)) lines.set(text, { text, left: state.tone === 'ok' ? daysTo(p.sale.closesOn) : undefined });
  }
  if (lines.size) return [...lines.values()];
  const over = plan.main.find((p) => stateOf(p).tone === 'no');
  if (!over) return [];
  if (over.sale.state === 'SOLD_OUT') return [{ text: '전석 매진으로 조기 마감', closed: true }, ...(plan.noSite ? [{ text: '현장 판매 없음', sub: true }] : [])];
  const watching = over.group === '관람';
  const rest = [plan.site && stateOf(plan.site).text, plan.groups.length > 1 && plan.watch ? (free(plan.watch) ? '관람 신청 가능' : '관람 예매 가능') : undefined, plan.noSite ? '현장 판매 없음' : undefined].filter(has);
  const name = plan.groups.length > 1 || watching ? over.group : '';
  return [{ text: withName(name, watching ? '사전 예매 마감' : '사전 신청 마감'), closed: true }, ...(rest.length ? [{ text: rest.join(', '), sub: true }] : [])];
}

/** 행사 전체의 마감 하나만 아는 행사 */
function wholeClosing(e: EventDetail): Closing[] {
  const d = e.source?.details;
  const word = applyWord(e);
  const closesAt = e.applyMethod === 'EXTERNAL' ? e.externalClosesAt : e.applyMethod === 'IN_APP' ? e.apply?.closesAt : undefined;
  const more = [
    d?.opensOn && daysTo(d.opensOn) > 0 ? `${monthDay(d.opensOn)}부터 ${word}` : undefined,
    d?.earlyBirdOn && daysTo(d.earlyBirdOn) >= 0 ? `얼리버드 ${monthDay(d.earlyBirdOn)}까지` : undefined,
    e.onsiteAlso ? `현장 ${word} 가능` : undefined,
  ].filter(has);
  const sub = more.length ? [{ text: more.join(', '), sub: true }] : [];
  const gone = closesAt ? Date.parse(closesAt) <= Date.now() : externalClosed(e) || e.apply?.state === 'CLOSED';
  if (gone) return [{ text: soldOut(d) ? '전석 매진으로 조기 마감' : `${e.onsiteAlso ? '사전 ' : ''}${word} 마감`, closed: true }, ...sub];
  if (closesAt) {
    const day = lastDay(closesAt);
    const time = timeLabel(closesAt);
    return [{ text: `${dayLabel(day)}${['23:59', '00:00'].includes(time) ? '까지' : ` ${time}`}`, left: daysTo(day) }, ...sub];
  }
  if (d?.closesNote) return [{ text: d.closesNote }, ...sub];
  return more.length ? [{ text: more.join(', ') }] : [];
}

// ── 가격 ──

export type PriceRow = { name: string; note?: string; amount?: string; state?: State };

export function priceRows(e: EventDetail): PriceRow[] {
  const d = e.source?.details;
  const lesson = isLesson(mainKind(e));
  const sold = soldOf(e);
  const nameOf = (p: Price, several: boolean) => (!p.label ? p.group : PLAIN_GROUPS.includes(p.group) || p.label.includes(p.group) || !several ? p.label : `${p.group} ${p.label}`);
  if (sold) {
    return sold
      .filter((p) => p.sale.state !== 'NOT_SOLD')
      .map((p) => ({
        name: nameOf(p, true),
        note: p.sale.condition ?? (lesson && p.sale.closesOn ? `${monthDay(p.sale.closesOn)}까지` : undefined),
        amount: p.amount === NO_AMOUNT ? undefined : p.amount,
        state: stateOf(p),
      }));
  }
  if (d?.prices?.length) {
    const several = new Set(d.prices.map((p) => p.group)).size > 1;
    return d.prices.map((p) => ({ name: nameOf(p, several), amount: p.amount === NO_AMOUNT ? undefined : priceNoteLabel(p.amount) }));
  }
  if (e.source?.priceNote) return [{ name: priceNoteLabel(e.source.priceNote) }];
  if (d) return [];
  const tickets = e.apply?.tickets ?? [];
  if (!tickets.length) return [{ name: '참가비', amount: e.paid ? '유료' : '무료' }];
  return tickets.map((t) => ({ name: t.name, amount: priceLabel(t.price) }));
}

// ── 참가 자격 ──

/** ok: 초록 · ask: 노랑 · plain: 색 없이 글만 */
export type Qualified = { tone: 'ok' | 'ask' | 'plain'; lines: string[]; note?: string; /** 내 포지션을 견줘 볼 조건이 있다 */ position: boolean };

/** 보일 것이 없으면 undefined */
export function qualifiedOf(e: EventDetail, mine?: Me['position']): Qualified | undefined {
  const page = e.source?.details?.page;
  const text = e.eligibility?.trim();
  const needs = page?.qualify ?? [];
  if (!text) {
    // 자격을 확인하지 않은 행사에 제한이 없다고 하지 않는다
    if (!page || ['SHOWCASE', 'REGULAR_SHOW'].includes(mainKind(e))) return undefined;
    return { tone: 'ok', lines: [], note: '참가 자격 제한 없음', position: false };
  }
  const lines = text.split('\n').filter((l) => l.trim());
  const position = needs.some((n) => n === 'MAJOR' || n === 'GENRE' || n === 'RECOMMENDED');
  if (!page || !needs.length) return { tone: page ? 'ask' : 'plain', lines, position };
  const asks = [needs.includes('TEAM') ? '팀으로 참가해야 해요' : undefined, needs.includes('FIRST_COME') ? '선착순 정원 확인 필요' : undefined].filter(has);
  const major = needs.includes('MAJOR') ? fitsMajor(text, mine?.danceMajor) : true;
  const genre = needs.includes('GENRE') ? fitsGenre(e.genres, mine?.genres) : true;
  if (major === false || major === undefined || genre === undefined) return { tone: 'plain', lines, position };
  if (asks.length || needs.includes('AGE') || !genre) return { tone: 'ask', lines, note: asks.join(', ') || undefined, position };
  return { tone: 'ok', lines, note: '조건에 맞아요', position };
}

/** '비전공자만'과 '전공자만'을 글에서 가린다. 둘 다 적혔으면 모르는 것으로 */
function fitsMajor(text: string, mine: boolean | null | undefined): boolean | undefined {
  const non = text.includes('비전공');
  const major = /(^|[^비])전공/.test(text);
  return mine == null || non === major ? undefined : mine === major;
}

const fitsGenre = (genres: Genre[], mine: Genre[] | undefined): boolean | undefined => (mine?.length ? genres.includes('ALL') || mine.some((g) => genres.includes(g)) : undefined);

// ── 하단 ──

export type Way = { label: string; via?: string; url: string };
export type Bar = {
  title: string;
  note?: string;
  label: string;
  /** go: 그 주소로 · pick: 어디에 신청할지 고르기 · others: 같은 유형의 목록 */
  go: { to: 'go'; url: string; /** 신청하러 가는 길이라 돌아오면 물어본다 */ apply: boolean } | { to: 'pick'; ways: Way[] } | { to: 'others' };
  /** 신청을 표시한 뒤라 버튼을 옅게 */
  quiet?: boolean;
};

const FEED = '피드 보러가기';
const wayLabel = (via: string | undefined) => (via === '웹사이트' ? '신청 사이트로 이동하기' : '신청 폼으로 이동하기');

/** 앱 안에서 신청하는 행사나 갈 곳이 없는 행사면 undefined */
export function barOf(e: EventDetail): Bar | undefined {
  if (e.status !== 'PUBLISHED' && e.status !== 'CANCELED') return undefined;
  const name = EVENT_KINDS[mainKind(e)];
  const others = { label: `다른 ${name} 보기`, go: { to: 'others' } } as const;
  if (e.status === 'CANCELED') return { title: `취소된 ${name}`, ...others };
  if (Date.parse(e.lastEndsAt) <= Date.now()) return { title: `지난 ${name}`, note: noApply(e) ? undefined : '신청이 끝났어요', ...others };
  const sold = soldOf(e);
  const bar = sold ? soldBar(e, sold) : wholeBar(e);
  if (!bar) return undefined;
  const shown: Bar = bar.url || bar.ways ? { title: bar.title, note: bar.note, label: bar.label, go: bar.ways ? { to: 'pick', ways: bar.ways } : { to: 'go', url: bar.url!, apply: bar.apply } } : { title: bar.title, note: bar.note, ...others };
  return e.appliedMark ? { ...shown, title: doneLabel(e, sold), note: dayLabel(seoulDate(e.startsAt)), quiet: true } : shown;
}

type Draft = { title: string; note?: string; label: string; url?: string; ways?: Way[]; apply: boolean };

function soldBar(e: EventDetail, sold: Sold[]): Draft {
  const plan = planOf(sold);
  const { ahead, site, watch } = plan;
  const origin = originOf(e) ?? hostsOf(e).find((h) => h.account)?.url;
  const title: string[] = [];
  if (ahead.length && ahead.every((p) => p.sale.via === '신청 없음')) {
    return { title: ahead.every(free) ? `${ahead[0].group} 무료` : '신청 없이 참가', note: '신청 없음', label: FEED, url: origin, apply: false };
  }
  if (isLesson(mainKind(e)) && ahead.length) title.push('수업 신청 가능');
  else {
    if (ahead.some((p) => p.group === '참가')) title.push('참가 신청 가능');
    if (site) title.push(stateOf(site).text);
    if (watch) title.push(free(watch) ? '관람 무료' : '관람 예매 가능');
    if (!title.length && ahead.length) title.push('신청 가능');
  }
  const via = ahead[0]?.sale.via;
  const note = via ? `${site && watch ? '관람은 ' : ''}${via === 'DM' ? 'DM으로 신청' : `${via}에서 신청`}` : site ? site.sale.condition?.split(',')[0] : plan.noSite ? '현장 판매 없음' : undefined;
  const state = title.join(', ') || marksOf(e)[0]?.label;
  if (!ahead.length) return { title: state, note, label: FEED, url: origin, apply: false };
  const ways = waysOf(e, sold, origin);
  const urls = new Set(ways.map((w) => w.url));
  if (urls.size > 1) return { title: state, note, label: ways.every((w) => w.via === '웹사이트') ? wayLabel('웹사이트') : wayLabel(undefined), ways, apply: true };
  const url = ways[0]?.url ?? origin;
  return { title: state, note, label: !url || isInstagram(url) ? FEED : wayLabel(via), url, apply: true };
}

/** 지금 신청할 수 있는 곳들. 주소가 다를 때만 나눈다. DM은 원본 게시물로 간다 */
function waysOf(e: EventDetail, sold: Sold[], origin: string | undefined): Way[] {
  const ways: (Way & { group: string; row: string })[] = [];
  for (const p of sold) {
    if (p.sale.onsite || p.sale.state === 'NOT_SOLD' || stateOf(p).tone !== 'ok') continue;
    const url = p.sale.via === 'DM' ? origin : (p.sale.url ?? origin);
    if (!url || ways.some((w) => w.group === p.group && w.url === url)) continue;
    const word = p.group === '관람' && !free(p) ? '예매' : '신청';
    const only = p.group === AFTER_PARTY ? p.sale.condition?.split(',')[0] : undefined;
    ways.push({ group: p.group, row: p.label ?? p.group, label: `${p.group === '수강료' ? '수업' : p.group} ${word}`, via: [only, p.sale.via].filter(has).join(', '), url });
  }
  // 같은 구분이 여러 폼이면 줄 이름으로 가른다
  return ways.map(({ group, row, ...w }) => (ways.filter((x) => x.group === group).length > 1 ? { ...w, label: row } : w));
}

function wholeBar(e: EventDetail): Draft | undefined {
  const target = applyTarget(e);
  if (!target) return undefined;
  const origin = originOf(e);
  const word = applyWord(e);
  const d = e.source?.details;
  const closing = wholeClosing(e)[0];
  const step = applyStep(e);
  if (step === 'EXTERNAL_CLOSED') return { title: marksOf(e)[0]?.label ?? `${word} 마감`, note: e.onsiteAlso ? `현장 ${word} 가능` : undefined, label: FEED, url: origin, apply: false };
  const links = applyLinks(e);
  const dm = dmOf(e);
  if (noApply(e)) return { title: '신청 없이 볼 수 있어요', label: FEED, url: origin, apply: false };
  const later = d?.opensOn && daysTo(d.opensOn) > 0;
  const title = later ? (closing?.text ?? '') : isLesson(mainKind(e)) ? '수업 신청 가능' : `${word} 가능`;
  const via = d?.applyVia?.find((v) => v !== 'DM 신청' && v !== '현장 신청');
  if (dm?.only || !links.length || links.every((l) => isInstagram(l.url))) {
    const url = origin ?? dm?.url ?? links[0]?.url;
    return { title, note: dm ? 'DM으로 신청' : undefined, label: FEED, url, apply: !later };
  }
  const note = via ? `${via}에서 ${word}` : undefined;
  const label = target.label.includes('폼') ? wayLabel(undefined) : target.label;
  return links.length > 1 ? { title, note, label, ways: links.map((l) => ({ label: l.label, url: l.url })), apply: true } : { title, note, label, url: links[0].url, apply: !later };
}

/** '참가 신청 완료'. 참가와 관람을 나눠 받는 행사는 무엇을 했는지 몰라 '신청 완료'라고만 */
export function doneLabel(e: EventDetail, sold = soldOf(e)): string {
  if (isLesson(mainKind(e))) return '수업 신청 완료';
  const groups = sold ? planOf(sold).groups : [];
  if (groups.length === 1 && groups[0] === '관람') return sold!.every((p) => p.sale.won === 0) ? '관람 신청 완료' : '관람 예매 완료';
  return groups.length === 1 && groups[0] === '참가' ? '참가 신청 완료' : `${applyWord(e)} 완료`;
}

// ── 글 ──

/** 소제목 아래의 문단과 점 목록 */
export type TextBlock = { title?: string; lines: { text: string; dot: boolean }[] };

/** '[환불]' 아래 '- 한 줄'. 소제목과 같은 줄에 글이 이어져도 읽는다 */
export function textBlocks(text: string | undefined): TextBlock[] {
  const blocks: TextBlock[] = [];
  for (const raw of (text ?? '').split('\n')) {
    const line = raw.trim();
    if (!line) continue;
    const head = /^\[([^\]]+)\]\s*(.*)$/.exec(line);
    if (head && blocks.at(-1)?.title !== head[1]) blocks.push({ title: head[1], lines: [] });
    else if (!blocks.length) blocks.push({ lines: [] });
    const body = head ? head[2] : line;
    if (body) blocks.at(-1)!.lines.push({ text: body.replace(/^-\s+/, ''), dot: /^-\s/.test(body) });
  }
  return blocks;
}

/** '본선: 당일공개' 줄 → 이름과 값. 쌍점이 없는 줄은 값만 */
export const pairsOf = (text: string | undefined): { name?: string; value: string }[] =>
  (text ?? '')
    .split('\n')
    .map((l) => l.trim())
    .filter(Boolean)
    .map((line) => {
      const at = line.indexOf(': ');
      return at > 0 ? { name: line.slice(0, at), value: line.slice(at + 2) } : { value: line };
    });

/** 나눠 둔 글이 있나. 없으면 설명 한 덩어리로 보인다 */
export function splitText(e: EventDetail): { intro?: string; timetable?: string; rule?: string; prize?: string } | undefined {
  const page = e.source?.details?.page;
  return page && (page.intro || page.timetable || page.rule || page.prize) ? page : undefined;
}

export const formatOf = (e: EventDetail, genres: string[]) => e.source?.details?.format ?? [kindsLabel(e.kinds), ...genres].join(', ');

/** 주최와 문의 줄. 문의가 계정이면 같은 모양의 줄로, 아니면 글로 */
export function contactsOf(e: EventDetail): { hosts: { name: string; account?: string; url?: string; clubId?: string }[]; note?: string } {
  const hosts = hostsOf(e).map((h) => (h.name === `@${h.account}` ? { ...h, account: undefined } : h));
  const contact = contactOf(e);
  const m = /^(.*?)\s*@([\w.]+)$/.exec(contact ?? '');
  if (!m) return { hosts, note: contact };
  return { hosts: [...hosts, { name: ['문의', m[1].replace(/^문의:?\s*/, '')].filter(has).join(' '), account: m[2], url: `https://www.instagram.com/${m[2]}/` }] };
}

// ── 목록 ──

/** 월요일부터 일요일까지 */
export const weekOf = (date: string) => addDays(date, 1 - weekday(date));

/** '이번 주' · '1/4 - 10' · '12/28 - 1/3' */
export function weekLabel(monday: string, today: string): string {
  if (monday === weekOf(today)) return '이번 주';
  const sunday = addDays(monday, 6);
  const short = (d: string) => `${Number(d.slice(5, 7))}/${Number(d.slice(8))}`;
  return `${short(monday)} - ${monday.slice(0, 7) === sunday.slice(0, 7) ? Number(sunday.slice(8)) : short(sunday)}`;
}
