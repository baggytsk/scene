import { monthDay, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';
import type { AppliedEvent, EventCard, EventDetail } from './api';
import { isClass, isInstagram, isShow, priceLabel, seatsLabel } from './codes';
import { applyStep, applyWord, canMark, externalClosed, feeOf, noApply } from './detail';

/** 행사 카드와 상세를 어떻게 읽히게 나누나. 앱과 웹이 같이 쓴다. 시트와 회원이 쓴 글 모두 줄 글이라 여기서 모양을 읽는다 */

const daysTo = (date: string) => Math.round((Date.parse(date) - Date.parse(todaySeoul())) / 86400_000);
/** 마감일. 0시 마감은 그 전날까지다 */
const lastDay = (iso: string) => seoulDate(new Date(Date.parse(iso) - 1).toISOString());

export type EventBadge = { label: string; tone: 'applied' | 'urgent' | 'soon' | 'soft' };

export const APPLIED: EventBadge = { label: '신청했어요', tone: 'applied' };

/** 클래스 묶음에서 마감 임박으로 보는 날 */
const SOON_DAYS = 7;
/** 이만큼 남으면 주황 */
const SOON_TONE_DAYS = 5;

/** 신청 마감이 지났고 아직 끝나지 않은 행사 */
export const closedAhead = (e: AppliedEvent) => 'applyClosed' in e && e.applyClosed && (!!e.weekly || Date.parse(e.endsAt) > Date.now());
/** 같은 날에는 신청 마감이 지난 행사를 뒤로 */
export const closedLast = (a: AppliedEvent, b: AppliedEvent) => Number(closedAhead(a)) - Number(closedAhead(b));
/** 목록 순서: 날짜, 신청 마감이 지났나, 시각 (서버와 같다) */
export const byDate = (a: AppliedEvent, b: AppliedEvent) => seoulDate(a.startsAt).localeCompare(seoulDate(b.startsAt)) || closedLast(a, b) || Date.parse(a.startsAt) - Date.parse(b.startsAt);

const isClosed = (e: Pick<EventCard, 'applyClosed' | 'closesAt'>) => e.applyClosed || (!!e.closesAt && Date.parse(e.closesAt) <= Date.now());

/** 카드의 배지, 두 개까지: 신청함, 신청 마감, 얼리버드 마감, 원데이(없으면 수시 신청), 관람. 앞 서버에는 oneDay가 없다 */
export function badgesOf(e: Pick<EventCard, 'status' | 'applyClosed' | 'closesAt' | 'source' | 'kinds' | 'applyMethod' | 'oneDay'>, applied = false): EventBadge[] {
  const soft = (label: string) => ({ label, tone: 'soft' as const });
  if (e.status === 'CANCELED') return [soft('취소됨')];
  const d = e.source?.details;
  const until = (name: string, left: number) => (left <= 0 ? { label: `오늘 ${name} 마감`, tone: 'urgent' as const } : { label: `${name} 마감 D-${left}`, tone: left <= SOON_TONE_DAYS ? ('soon' as const) : ('soft' as const) });
  // 읽어 둔 사이에 마감이 지났을 수 있다
  const closed = isClosed(e);
  const closing = closed ? soft('신청 마감') : e.closesAt ? until('신청', daysTo(lastDay(e.closesAt))) : undefined;
  const open = closed ? undefined : e.oneDay === true ? soft('원데이 신청 가능') : !e.closesAt && isClass(e.kinds) && anytime(e) ? soft('수시 신청') : undefined;
  const early = !closed && d?.earlyBirdOn ? daysTo(d.earlyBirdOn) : -1;
  return [applied ? APPLIED : undefined, closing, early >= 0 ? until('얼리버드', early) : undefined, open, d?.viewing === 'YES' ? soft('관람 가능') : undefined]
    .filter((b): b is EventBadge => !!b)
    .slice(0, 2);
}

/** 먼저 오는 날: 신청 마감과 얼리버드 마감 가운데 */
function dueOn(e: Pick<EventCard, 'closesAt' | 'source'>): { day: string; early: boolean } | undefined {
  const close = e.closesAt ? lastDay(e.closesAt) : undefined;
  const early = e.source?.details?.earlyBirdOn;
  if (early && daysTo(early) >= 0 && (!close || early < close)) return { day: early, early: true };
  return close ? { day: close, early: false } : undefined;
}

/** 이미 시작했나. 날짜만 아는 행사는 0시로 저장되어 있다 */
const begun = (e: EventCard) => (e.source?.timeKnown === 'DATE_ONLY' ? seoulDate(e.startsAt) < todaySeoul() : Date.parse(e.startsAt) <= Date.now());

/** 지금 신청할 수 있는 행사 몇 개, 이미 신청한 것은 뺀다. 마감(얼리버드 포함)이 가까운 것 → 곧 시작하는 것 → 진행 중인 것 */
export function closingSoon(rows: EventCard[], applied: string[], count: number): EventCard[] {
  const now = Date.now();
  const open = rows.filter((e) => e.status === 'PUBLISHED' && !isClosed(e) && !applied.includes(e.eventId) && Date.parse(e.endsAt) > now);
  const due = open
    .filter(dueOn)
    .sort((a, b) => dueOn(a)!.day.localeCompare(dueOn(b)!.day) || Date.parse(a.closesAt ?? a.startsAt) - Date.parse(b.closesAt ?? b.startsAt));
  const rest = open.filter((e) => !dueOn(e));
  return [...due, ...rest.filter((e) => !begun(e)), ...rest.filter(begun)].slice(0, count);
}

/** 추천 행사: 지금 신청할 수 있는 것을 내 장르, 올장르, 나머지 순으로. 같은 순서 안에서는 closingSoon과 같다 */
export function recommended(rows: EventCard[], applied: string[], genres: readonly string[], count: number): EventCard[] {
  const rank = (e: EventCard) => (e.genres.some((g) => genres.includes(g)) ? 0 : e.genres.includes('ALL') ? 1 : 2);
  return closingSoon(rows, applied, rows.length)
    .sort((a, b) => rank(a) - rank(b))
    .slice(0, count);
}

/** 클래스 목록의 묶음. 위에서부터 한 묶음에만 넣는다. 마감되거나 취소된 것은 맨 끝 */
export function classGroups(rows: EventCard[]): { title: string; data: EventCard[] }[] {
  const done = (e: EventCard) => e.status === 'CANCELED' || isClosed(e);
  const soon = (e: EventCard) => !!e.closesAt && daysTo(lastDay(e.closesAt)) <= SOON_DAYS;
  const open = rows.filter((e) => !done(e));
  const later = open.filter((e) => !soon(e));
  return [
    { title: '신청 마감 임박', data: open.filter(soon).sort((a, b) => Date.parse(a.closesAt!) - Date.parse(b.closesAt!)) },
    { title: '진행 중', data: later.filter(begun) },
    { title: '진행 예정', data: later.filter((e) => !begun(e)) },
    { title: '신청 마감', data: rows.filter(done) },
  ].filter((g) => g.data.length);
}

/** 신청 시작 전 */
const notOpen = (e: Pick<EventDetail, 'source'>) => !!e.source?.details?.opensOn && daysTo(e.source.details.opensOn) > 0;

/** 지금 마감 없이 신청을 받나 */
const anytime = (e: Pick<EventDetail, 'applyMethod' | 'source'>) => e.applyMethod !== 'ONSITE' && !e.source?.details?.closesNote && !noApply(e) && !notOpen(e);

/** 카드의 장소: 앞은 진하게 '서울 동대문구', 뒤는 흐리게 '블루라움 안암점' */
export const areaOf = (e: Pick<EventCard, 'source'>, region: string) => e.source?.details?.area ?? region;

/** 신청 마감 칸: 첫 줄은 얼마나 남았나, 둘째 줄은 날짜와 다른 길. 알릴 것이 없으면 undefined */
export function closingOf(e: EventDetail): { main: string; more: string[] } | undefined {
  const d = e.source?.details;
  const closesAt = e.applyMethod === 'EXTERNAL' ? e.externalClosesAt : e.apply?.closesAt;
  if (Date.parse(e.lastEndsAt) <= Date.now()) return { main: '지난 행사', more: [] };
  const more: string[] = [];
  const word = applyWord(e);
  const over = `${e.onsiteAlso ? '온라인 ' : ''}${word} 마감`;
  if (d?.opensOn && daysTo(d.opensOn) > 0) more.push(`${monthDay(d.opensOn)}부터 ${word}`);
  if (d?.earlyBirdOn && daysTo(d.earlyBirdOn) >= 0) more.push(`얼리버드 ${monthDay(d.earlyBirdOn)}까지`);
  if (e.onsiteAlso) more.push(`현장 ${word} 가능`);
  if (e.applyMethod === 'ONSITE') return { main: '현장에서 신청', more };
  if (closesAt) {
    const day = lastDay(closesAt);
    const time = ['23:59', '00:00'].includes(timeLabel(closesAt)) ? '' : ` ${timeLabel(closesAt)}`;
    const line = `${e.onsiteAlso ? `온라인 ${word} ` : ''}${monthDay(day)}${time} 마감`;
    const left = daysTo(day);
    return { main: Date.parse(closesAt) <= Date.now() ? over : left <= 0 ? `오늘 ${word} 마감` : `${word} 마감 D-${left}`, more: [line, ...more] };
  }
  if (externalClosed(e)) return { main: over, more };
  if (d?.closesNote) return { main: d.closesNote, more };
  if (isClass(e.kinds) && anytime(e) && (e.applyMethod === 'EXTERNAL' || e.apply?.state === 'OPEN')) return { main: e.oneDay === true ? '원데이 신청 가능' : '수시 신청 가능', more };
  return more.length ? { main: more[0], more: more.slice(1) } : undefined;
}

/** '12월 16일 24:00까지 취소할 수 있어요'. 앱 안 신청은 마감까지 취소할 수 있다 */
export function cancelNote(closesAt: string | undefined): string | undefined {
  if (!closesAt || Date.parse(closesAt) <= Date.now()) return undefined;
  const time = timeLabel(closesAt);
  return `${monthDay(lastDay(closesAt))} ${time === '00:00' ? '24:00' : time}까지 취소할 수 있어요`;
}

export type PriceGroup = { title?: string; lines: { label: string; amount: string }[] };

/** 가격: 같은 그룹끼리 모은다. 구분이 하나뿐이면 그룹 이름이 곧 줄 이름이다 */
export function pricesOf(e: EventDetail): PriceGroup[] {
  const d = e.source?.details;
  if (d?.prices?.length) {
    const groups = new Map<string, { label: string; amount: string }[]>();
    for (const p of d.prices) groups.set(p.group, [...(groups.get(p.group) ?? []), { label: p.label ?? p.group, amount: p.amount }]);
    return [...groups].map(([group, lines]) => (lines.length === 1 && lines[0].label === group ? { lines } : { title: group, lines }));
  }
  if (d) return [];
  const tickets = e.apply?.tickets ?? [];
  if (tickets.length) return tickets.map((t) => ({ lines: [{ label: t.name, amount: priceLabel(t.price) }] }));
  return [{ lines: [{ label: '참가비', amount: feeOf(e) }] }];
}

/** 관람할 수 없거나 물어봐야 하면 가격 아래에 */
export const viewingNote = (e: EventDetail) => ({ YES: undefined, NO: '관람은 할 수 없는 행사예요.', ASK: '관람은 주최에 문의해 주세요.' })[e.source?.details?.viewing ?? 'YES'];

/** 가격을 알리지 않는 수업. 줄에 'DM'이라 적힌 것만 (카카오톡 채널로 묻는 곳도 있다) */
export const feeNote = (e: EventDetail) =>
  isClass(e.kinds) && e.source?.details?.prices?.some((p) => /DM/i.test(p.amount) && !/\d/.test(p.amount)) ? '수강료와 환불은 DM으로 문의하세요.' : undefined;

/** 쉼표로 나누되 괄호 안과 '1,000'은 그대로 */
const split = (text: string) => text.split(/,\s+(?![^()]*\))/).map((v) => v.trim()).filter(Boolean);

export type Block = { title?: string; items: string[]; rows: { label: string; value: string }[] };

const RANK = /^((?:최종 |공동 )?(?:우승|준우승)|MVP|\d+\s*[등위]|\d+강|Best\s*\d+|\d(?:st|nd|rd|th)\s*winner)\s*[:：]?\s+(.+)$/i;

/** '[머리글] 하나, 둘'이나 머리글 아래 '- 항목' 줄 → 묶음. 머리글이 없는 글은 문단 그대로 (회원이 쓴 글의 빈 줄은 지킨다). sentences면 쉼표에서 나누지 않는다 */
export function blocksOf(text: string | undefined, sentences = false): Block[] {
  if (!text) return [];
  if (!/^\s*\[[^\]]+\]/m.test(text)) return [{ items: [text], rows: [] }];
  const blocks: Block[] = [];
  for (const raw of text.split('\n')) {
    const line = raw.trim();
    if (!line) continue;
    const head = /^\[([^\]]+)\]\s*(.*)$/.exec(line);
    let now = blocks.at(-1);
    if (head && (!now || now.title !== head[1])) blocks.push((now = { title: head[1], items: [], rows: [] }));
    if (!now) blocks.push((now = { items: [], rows: [] }));
    for (const item of head ? (sentences ? [head[2]] : split(head[2])) : [line.replace(/^-\s*/, '')]) {
      const rank = now.title?.includes('상금') ? RANK.exec(item) : null;
      if (rank) now.rows.push({ label: rank[1], value: rank[2] });
      else if (item) now.items.push(item);
    }
  }
  return blocks;
}

export type Cast = { label?: string; names: { name: string; team?: string }[] };

/** 'JUDGE: 이름 (소속), 이름' 줄 → 이름표와 이름들. 이름표가 없는 줄은 글 그대로 */
export function lineupOf(text: string | undefined): Cast[] {
  return (text ?? '')
    .split('\n')
    .map((v) => v.trim())
    .filter(Boolean)
    .map((line) => {
      const m = /^([^:]{1,40}?)\s*:\s*(?!\d\d(?!\d))(.+)$/.exec(line);
      if (!m) return { names: [{ name: line }] };
      return {
        label: m[1],
        names: split(m[2]).map((v) => {
          const team = /^(.*\S)\s*\(([^()]+)\)$/.exec(v);
          return team ? { name: team[1], team: team[2] } : { name: v };
        }),
      };
    });
}

/** 주최 이름과 인스타 프로필. 회원이 연 행사는 동아리나 별명 */
export function hostsOf(e: EventDetail): { name: string; url?: string; /** 인스타 계정 */ account?: string; clubId?: string }[] {
  const hosts = e.source?.details?.hosts;
  if (hosts?.length) return hosts.map((h) => ({ ...h, account: accountOf(h.url) }));
  return [{ name: e.host.club?.name ?? e.host.nickname ?? '(탈퇴한 회원)', clubId: e.host.club?.clubId }];
}

/** 문의 글. 주최 계정으로 DM하라는 말뿐이면 단추가 대신한다 */
export function contactOf(e: EventDetail): string | undefined {
  const contact = e.source?.details?.contact;
  const rest = hostsOf(e).reduce((text, h) => (h.account ? text.replaceAll(`@${h.account}`, '') : text), contact ?? '');
  return /^(\s|,|인스타그램|인스타|DM|으로|로|문의)*$/i.test(rest) && rest !== contact ? undefined : contact;
}

/** 'https://www.instagram.com/90s_flavor/' → '90s_flavor'. 게시물 주소면 없음 */
function accountOf(url: string | undefined): string | undefined {
  const name = isInstagram(url) ? /instagram\.com\/([\w.]+)\/?(?:[?#]|$)/i.exec(url ?? '')?.[1] : undefined;
  return name && !['p', 'reel', 'tv', 'stories'].includes(name) ? name : undefined;
}

/** 신청하러 갈 곳들. 여럿이면 이름을 보고 고른다. 신청을 받지 않는 행사는 없다 */
export function applyLinks(e: EventDetail): { label: string; url: string }[] {
  const d = e.source?.details;
  if (e.applyMethod !== 'EXTERNAL' || externalClosed(e) || noApply(e)) return [];
  if (d?.links?.length) return d.links;
  return e.externalUrl ? [{ label: '신청 페이지', url: e.externalUrl }] : [];
}

const VIA_DM = 'DM 신청';

/** DM으로 신청을 받는 행사의 받는 계정과 그 프로필 주소. DM으로 받지 않으면 없음 */
export function dmOf(e: EventDetail): { account?: string; url?: string; /** 다른 신청 방법은 없다 */ only: boolean } | undefined {
  const via = e.source?.details?.applyVia ?? [];
  if (e.applyMethod !== 'EXTERNAL' || !via.includes(VIA_DM)) return undefined;
  const link = [...(e.source?.details?.links?.map((l) => l.url) ?? []), e.externalUrl].find((url) => accountOf(url));
  const host = hostsOf(e).find((h) => h.account);
  return { account: accountOf(link) ?? host?.account, url: link ?? host?.url, only: via.every((v) => v === VIA_DM || v === '현장 신청') };
}

/** 이미 신청한 것을 고치러 갈 곳. 신청 정보는 SCENE에 없어 신청한 곳으로 보낸다 */
export function whereApplied(e: EventDetail): string | undefined {
  const dm = dmOf(e);
  const links = applyLinks(e);
  return (dm?.only ? dm.url : links.length === 1 ? links[0].url : undefined) ?? originOf(e) ?? e.externalUrl;
}

/** 구글폼 · 네이버폼으로 가는 링크. 네이버의 짧은 주소는 지도에도 쓰여 이름까지 본다 */
const isForm = ({ label, url }: { label: string; url: string }) =>
  (/^https?:\/\/naver\.me\//i.test(url) && label.includes('네이버폼')) || /^https?:\/\/(docs\.google\.com\/forms|forms\.gle|(m\.)?form\.naver\.com|form\.office\.naver\.com)([/?#]|$)/i.test(url);

/** 상세 아래 바: 왼쪽 두 줄과 버튼. 앱과 웹이 같이 쓴다. 앱 안에서 신청하는 행사, 현장에서만 받는 행사, 공개 전이면 undefined */
export type ApplyTarget = {
  title: string;
  note: string;
  /** 내가 신청했다고 표시한 행사 (초록) */
  applied?: boolean;
  label: string;
  /** notice: 원본 공지(인스타그램)라 나가기 전에 알린다 · link: 신청하는 곳 · pick: 여럿 가운데 고르기 · origin: 원본 공지를 보기만 · others: 다른 행사 목록 */
  go: 'notice' | 'link' | 'pick' | 'origin' | 'others';
  url?: string;
};

export function applyTarget(e: EventDetail): ApplyTarget | undefined {
  const step = applyStep(e);
  const noun = isClass(e.kinds) ? '클래스' : '행사';
  const word = applyWord(e);
  const topic = word === '예매' ? '예매는' : '신청은';
  const origin = originOf(e) ?? e.externalUrl;
  const others = (title: string): ApplyTarget => ({ title, note: `다른 ${noun}를 둘러보세요`, label: `다른 ${noun} 보기`, go: 'others' });
  const marked = (t: ApplyTarget): ApplyTarget => (e.appliedMark ? { ...t, title: APPLIED.label, note: `직접 표시한 ${noun}예요`, applied: true } : t);

  if (e.status === 'CANCELED') return others(`취소된 ${noun}`);
  if (step === 'ENDED') return others(`지난 ${noun}`);
  if (step === 'EXTERNAL_CLOSED') {
    const title = closingOf(e)?.main ?? `${word} 마감`;
    return marked(e.onsiteAlso && origin ? { title, note: `현장 ${topic} 원본 공지에서 확인해요`, label: '원본 공지 보기', go: 'origin', url: origin } : others(title));
  }
  if (step !== 'EXTERNAL') return undefined;

  const links = applyLinks(e);
  const dm = dmOf(e);
  // 구경만 하는 행사
  const title = noApply(e) ? '신청 없이 볼 수 있어요' : (closingOf(e)?.main ?? `앱 밖에서 ${word}`);
  if (!links.length && !dm?.url) {
    if (origin) return marked({ title, note: '자세한 내용은 원본 공지에 있어요', label: '원본 공지 보기', go: 'origin', url: origin });
    // 신청하는 곳도 원본도 적혀 있지 않다
    return marked(noApply(e) ? others(title) : { ...others(title), note: `${topic} 주최에 문의해 주세요` });
  }
  if (dm?.only || links.every((l) => isInstagram(l.url))) {
    const url = dm ? (originOf(e) ?? dm.url ?? links[0]?.url) : links[0].url;
    return marked({ title, note: `${topic} 주최 인스타그램${dm ? ' DM으로' : '에서'} 해요`, label: '원본 공지 보기', ...(links.length > 1 && !dm ? { go: 'pick' } : { go: 'notice', url }) });
  }
  const form = links.every(isForm);
  const where = isShow(e.kinds)
    ? { label: '예매하러 가기', note: `예매는 외부 ${form ? '예매 폼' : '예매처'}에서 해요` }
    : form
      ? { label: '신청 폼으로 이동하기', note: '신청은 외부 신청 폼에서 해요' }
      : { label: '신청 사이트로 이동하기', note: '외부 사이트에서 신청해요' };
  return marked({ title, ...where, ...(links.length > 1 ? { go: 'pick' } : { go: 'link', url: links[0].url }) });
}

/** 인스타그램으로 나가기 전에 알리는 말 */
export function leaveNote(e: EventDetail): string {
  const dm = dmOf(e);
  const word = applyWord(e);
  const how = dm ? `주최 인스타그램 DM${dm.account ? `(@${dm.account})` : ''}으로` : '주최 인스타그램에서';
  return `${word === '예매' ? '예매는' : '신청은'} ${how} 해요. SCENE에서는 접수되지 않아요.${canMark(e) ? ` 행사 상세에서 ${word}했다고 표시할 수 있어요.` : ''}`;
}

/** 관리하는 사람에게만 보이는 신청 수 */
export function seatsOf(e: EventDetail): string | undefined {
  const tickets = e.apply?.tickets ?? [];
  if (!e.manage?.manageable || e.status !== 'PUBLISHED' || !tickets.length) return undefined;
  return seatsLabel(tickets) ?? `${tickets.reduce((sum, t) => sum + (t.appliedCount ?? 0), 0)}명`;
}

/** 원본 공지 주소 */
export const originOf = (e: EventDetail) => e.source?.url ?? e.instagramUrl;

