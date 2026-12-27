import { monthDay, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';
import type { AppliedEvent, EventCard, EventDetail } from './api';
import { isClass, isInstagram, priceLabel, seatsLabel } from './codes';
import { externalClosed, feeOf, noApply } from './detail';

/** 행사 카드와 상세를 어떻게 읽히게 나누나. 앱과 웹이 같이 쓴다. 시트와 회원이 쓴 글 모두 줄 글이라 여기서 모양을 읽는다 */

const daysTo = (date: string) => Math.round((Date.parse(date) - Date.parse(todaySeoul())) / 86400_000);
/** 마감일. 0시 마감은 그 전날까지다 */
const lastDay = (iso: string) => seoulDate(new Date(Date.parse(iso) - 1).toISOString());

export type EventBadge = { label: string; /** 검은 바탕. 급하지 않으면 흐리게 */ strong: boolean; tone: 'applied' | 'urgent' | 'soon' | 'soft' };

/** 이만큼 남으면 급한 것으로 */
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

/** 카드의 배지, 두 개까지. 앞의 것이 더 급하다. 하루만 들을 수 있는 수업이면 '수시 신청' 대신 그것을 알린다 (앞 서버에는 oneDay가 없다) */
export function badgesOf(e: Pick<EventCard, 'status' | 'applyClosed' | 'closesAt' | 'source' | 'kinds' | 'applyMethod' | 'oneDay'>, applied = false): EventBadge[] {
  const soft = (label: string) => ({ label, strong: false, tone: 'soft' as const });
  if (e.status === 'CANCELED') return [soft('취소됨')];
  const d = e.source?.details;
  const until = (name: string, left: number) => (left <= 0 ? { label: `오늘 ${name} 마감`, strong: true, tone: 'urgent' as const } : { label: `${name} 마감 D-${left}`, strong: left <= SOON_DAYS, tone: left <= SOON_TONE_DAYS ? ('soon' as const) : ('soft' as const) });
  // 읽어 둔 사이에 마감이 지났을 수 있다
  const closed = isClosed(e);
  const closing = () => {
    if (closed) return soft('신청 마감');
    if (e.closesAt) return until('신청', daysTo(lastDay(e.closesAt)));
    return isClass(e.kinds) && anytime(e) && !e.oneDay ? soft('수시 신청') : undefined;
  };
  const early = !closed && d?.earlyBirdOn ? daysTo(d.earlyBirdOn) : -1;
  return [applied ? { label: '신청완료', strong: true, tone: 'applied' as const } : closing(), early >= 0 ? until('얼리버드', early) : undefined, e.oneDay ? soft('원데이 신청 가능') : undefined, d?.viewing === 'YES' ? soft('관람 가능') : undefined]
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

/** 한 줄에 하나만 보일 때의 배지: 신청했으면 신청완료, 아니면 먼저 오는 마감 */
export function firstBadge(e: EventCard, applied = false): EventBadge | undefined {
  const badges = badgesOf(e, applied);
  return !applied && dueOn(e)?.early && !isClosed(e) ? (badges.find((b) => b.label.includes('얼리버드')) ?? badges[0]) : badges[0];
}

/** 지금 신청할 수 있는 행사 몇 개, 이미 신청한 것은 뺀다. 마감(얼리버드 포함)이 가까운 것 → 곧 시작하는 것 → 진행 중인 것 */
export function closingSoon(rows: EventCard[], applied: string[], count: number): EventCard[] {
  const now = Date.now();
  const today = todaySeoul();
  const open = rows.filter((e) => e.status === 'PUBLISHED' && !isClosed(e) && !applied.includes(e.eventId) && Date.parse(e.endsAt) > now);
  // 날짜만 아는 행사는 0시로 저장되어 있다
  const begun = (e: EventCard) => (e.source?.timeKnown === 'DATE_ONLY' ? seoulDate(e.startsAt) < today : Date.parse(e.startsAt) <= now);
  const due = open
    .filter(dueOn)
    .sort((a, b) => dueOn(a)!.day.localeCompare(dueOn(b)!.day) || Date.parse(a.closesAt ?? a.startsAt) - Date.parse(b.closesAt ?? b.startsAt));
  const rest = open.filter((e) => !dueOn(e));
  return [...due, ...rest.filter((e) => !begun(e)), ...rest.filter(begun)].slice(0, count);
}

/** 클래스 목록의 묶음. 신청 마감이 있는 것을 가까운 순으로 먼저, 그다음 마감 없이 받는 것 */
export function classGroups(rows: EventCard[]): { title: string; data: EventCard[] }[] {
  const closing = rows.filter((e) => e.closesAt && !e.applyClosed && e.status !== 'CANCELED').sort((a, b) => Date.parse(a.closesAt!) - Date.parse(b.closesAt!));
  const open = rows.filter((e) => !e.closesAt && !e.applyClosed && e.status !== 'CANCELED');
  const rest = rows.filter((e) => e.applyClosed || e.status === 'CANCELED');
  return [
    { title: '신청 마감 임박', data: closing },
    { title: '수시 신청 가능', data: open },
    { title: '신청 마감', data: rest },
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
  if (d?.opensOn && daysTo(d.opensOn) > 0) more.push(`${monthDay(d.opensOn)}부터 신청`);
  if (d?.earlyBirdOn && daysTo(d.earlyBirdOn) >= 0) more.push(`얼리버드 ${monthDay(d.earlyBirdOn)}까지`);
  if (e.onsiteAlso) more.push('현장 신청 가능');
  if (e.applyMethod === 'ONSITE') return { main: '현장에서 신청', more };
  if (closesAt) {
    const day = lastDay(closesAt);
    const time = ['23:59', '00:00'].includes(timeLabel(closesAt)) ? '' : ` ${timeLabel(closesAt)}`;
    const line = `${e.onsiteAlso ? '온라인 신청 ' : ''}${monthDay(day)}${time} 마감`;
    const left = daysTo(day);
    return { main: Date.parse(closesAt) <= Date.now() ? '신청 마감' : left <= 0 ? '오늘 신청 마감' : `신청 마감 D-${left}`, more: [line, ...more] };
  }
  if (externalClosed(e)) return { main: '신청 마감', more };
  if (d?.closesNote) return { main: d.closesNote, more };
  if (isClass(e.kinds) && anytime(e) && (e.applyMethod === 'EXTERNAL' || e.apply?.state === 'OPEN')) return { main: '수시 신청 가능', more };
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

/** 신청 버튼 곁 한 줄 */
export function applyNote(e: EventDetail): string {
  const dm = dmOf(e);
  if (dm) {
    const others = dm.only ? [] : e.source!.details!.applyVia!.filter((v) => v !== VIA_DM && v !== '현장 신청');
    return `${[...others, 'DM'].join(', ')}으로 신청해요${dm.account ? `\n@${dm.account}` : ''}`;
  }
  const links = applyLinks(e);
  if (links.every((l) => isInstagram(l.url))) return '신청은 주최 인스타그램에서 진행';
  const form = e.source?.details?.applyVia?.find((v) => v.endsWith('폼'));
  return `신청은 주최 ${form ?? '신청 페이지'}에서 진행`;
}

/** 관리하는 사람에게만 보이는 신청 수 */
export function seatsOf(e: EventDetail): string | undefined {
  const tickets = e.apply?.tickets ?? [];
  if (!e.manage?.manageable || e.status !== 'PUBLISHED' || !tickets.length) return undefined;
  return seatsLabel(tickets) ?? `${tickets.reduce((sum, t) => sum + (t.appliedCount ?? 0), 0)}명`;
}

/** 원본 공지 주소 */
export const originOf = (e: EventDetail) => e.source?.url ?? e.instagramUrl;

