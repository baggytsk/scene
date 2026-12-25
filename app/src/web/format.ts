import type { EventCard } from '../event/api';
import { dayLabel, seoulDate, timeLabel, todaySeoul } from '../reservation/seoul';

/** 웹 목업의 글 모양: '2027년 1월 16일 토요일 13:00'. 계산은 reservation/seoul.ts가 한다 */
/** '2027년 1월 16일 토요일' */
export const fullDay = (date: string) => `${Number(date.slice(0, 4))}년 ${dayLabel(date)}`;

type Timed = Pick<EventCard, 'startsAt'> & Partial<Pick<EventCard, 'source'>>;

/** 시각만. 모르면 undefined */
export const clock = (e: Timed) => (e.source?.timeKnown === 'DATE_ONLY' ? undefined : timeLabel(e.startsAt));

/** 하루 안의 순서. 시간을 모르는 행사는 맨 뒤 */
export const byClock = (a: Timed & { title: string }, b: Timed & { title: string }) => (clock(a) ?? '99').localeCompare(clock(b) ?? '99') || a.title.localeCompare(b.title);

export const isToday = (iso: string) => seoulDate(iso) === todaySeoul();
