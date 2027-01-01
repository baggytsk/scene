import type { components } from '../api/schema';
import { GENRES, REGIONS, type Genre, type Region } from '../club/codes';
import { eventLabel, monthDay, seoulDate } from '../reservation/seoul';
import { APPLY_METHODS, EVENT_KINDS, kindsLabel, type ApplyMethod, type EventKind } from './codes';
import type { EventBody } from './api';
import { weeklyLabel, type Weekday } from './when';

export type ImportLine = components['schemas']['ImportLine'];
export type ImportBatch = components['schemas']['ImportBatch'];
export type SheetMissing = components['schemas']['SheetMissing'];
export type SheetResult = components['schemas']['SheetResult'];

/** 등록 파일이나 시트의 한 줄 */
export type ImportRow = {
  /** 시트의 행 번호 */
  row: number;
  /** 시트의 등록 판단이 이미 올린 행사 ('등록 완료' · '최신화 필요') */
  done?: boolean;
  /** '최신화 필요': 바뀐 내용을 반영한 뒤에만 '등록 완료'로 바꾼다 */
  stale?: boolean;
  /** 시트에 등록 완료와 등록 일시가 모두 적혀 있다 (시트에서 불러왔을 때만) */
  written?: boolean;
  /** 포스터 파일 이름 */
  poster?: string;
  /** 드라이브에서 그 이름인 파일, 최근 것부터 (시트에서 불러왔을 때만) */
  files?: components['schemas']['SheetPoster'][];
  /** 사람이 한 번 볼 것 */
  look?: string[];
  event: EventBody;
};

/** 변환할 때 걸려 넣을 수 없는 행 */
export type Rejected = { row: number; title: string; date?: string; reason: string };

/** 파일 이름은 NFC로 맞춘다: 맥은 한글 이름을 풀어서 저장할 수 있다 */
export const fileKey = (name: string) => name.normalize('NFC');

export function parseImport(text: string): { rows: ImportRow[]; rejected: Rejected[] } {
  const body = JSON.parse(text) as { events?: unknown; rejected?: Rejected[] };
  const rows = body?.events;
  if (!Array.isArray(rows) || rows.length === 0 || rows.some((r) => typeof r?.row !== 'number' || typeof r?.event?.title !== 'string')) {
    throw new Error('등록 파일이 아니에요');
  }
  return { rows: rows as ImportRow[], rejected: body.rejected ?? [] };
}

export const FIELDS: Record<string, string> = {
  title: '행사명', kinds: '유형', genres: '장르', startsAt: '시작', endsAt: '끝', timeKnown: '아는 시각', region: '지역', placeName: '장소',
  address: '주소', hostName: '주최', paid: '참가비', priceNote: '가격 글', applyMethod: '신청 방식', externalUrl: '신청 링크',
  externalClosesAt: '신청 마감', onsiteAlso: '현장 신청', instagramUrl: '인스타그램', description: '사이드와 룰', lineup: '라인업',
  eligibility: '참가 자격', notes: '안내', source: '출처', 'source.hostName': '주최', 'source.priceNote': '가격 글',
  prices: '가격', hosts: '주최', links: '신청 링크', applyVia: '신청 방식', format: '형식 문구', viewing: '관람', account: '출처 계정', area: '지역',
  closesNote: '마감 글', opensOn: '신청 시작일', earlyBirdOn: '얼리버드 마감일', contact: '문의', weekly: '매주 요일',
  mainKind: '대표 유형', dates: '날짜', entry: '입장 · 접수', placeNote: '장소 안내', qualify: '자격 조건', page: '소개, 룰, 타임테이블, 상금',
};

const QUALIFY: Record<string, string> = { NONE: '없음', RECOMMENDED: '추천', MAJOR: '전공', GENRE: '장르', TEAM: '팀', AGE: '나이', FIRST_COME: '선착순' };
const VIEWING: Record<string, string> = { YES: '관람 가능', NO: '관람 불가', ASK: '문의 필요' };
const TIMES: Record<string, string> = { FULL: '시작과 끝', START_ONLY: '시작만', DATE_ONLY: '날짜만' };

/** 달라진 칸의 값을 사람이 읽는 글자로 */
export function valueLabel(field: string, value: string | undefined): string {
  if (value == null || value === '') return '없음';
  switch (field) {
    case 'kinds':
      return kindsLabel(value.split(',') as EventKind[]);
    case 'mainKind':
      return EVENT_KINDS[value as EventKind];
    case 'qualify':
      return value.replace(/[A-Z_]+/g, (q) => QUALIFY[q] ?? q);
    case 'viewing':
      return VIEWING[value];
    case 'genres':
      return value.split(',').map((g) => GENRES[g as Genre]).join(', ');
    case 'region':
      return REGIONS[value as Region];
    case 'applyMethod':
      return APPLY_METHODS[value as ApplyMethod];
    case 'timeKnown':
      return TIMES[value];
    case 'startsAt':
    case 'endsAt':
    case 'externalClosesAt':
      return eventLabel(value);
    case 'paid':
      return value === 'true' ? '유료' : '무료';
    case 'weekly': {
      const [days, until] = value.split('/');
      return `${weeklyLabel(days.split(',') as Weekday[])}${until ? ` ${monthDay(until)}까지` : ''}`;
    }
    case 'onsiteAlso':
      return value === 'true' ? '가능' : '안 됨';
    default:
      return value;
  }
}

/**
 * 포스터를 어떻게 할지: 시트와 드라이브를 따른다. put: 붙인다 · replace: 드라이브 파일로 바꾼다 · drop: 시트에서 비워 뺀다 ·
 * removed: 앱에서 뺐고 원본을 몰라 직접 골라야만 붙인다 · keep: 그대로 · none: 파일이 없다
 */
export type PosterPlan = 'put' | 'replace' | 'drop' | 'removed' | 'keep' | 'none';

export function posterPlan(line: ImportLine, row: ImportRow, hasFile: boolean): PosterPlan {
  // 시트에서 불러왔고 칸이 비었다. 파일 이름이 틀린 것은 실수일 수 있어 빼지 않는다
  if (row.files && !row.poster) return line.hasPoster ? 'drop' : 'none';
  if (row.files ? !row.files.length : !hasFile) return line.hasPoster ? 'keep' : 'none';
  if (!line.eventId) return 'put';
  if (!row.files) return line.hasPoster ? 'keep' : line.posterMd5 == null ? 'put' : 'removed';
  if (row.files[0].md5 === line.posterMd5) return 'keep';
  if (line.hasPoster) return 'replace';
  return line.posterMd5 === '' ? 'removed' : 'put';
}

/** 같은 이름의 포스터가 여럿이라 사람이 봐야 하나 */
export const ambiguous = (plan: PosterPlan, row: ImportRow) => (plan === 'put' || plan === 'replace') && (row.files?.length ?? 0) > 1;

export type Group = 'NEW' | 'CHANGED' | 'SAME' | 'OUT';

/**
 * 화면의 네 묶음. 포스터만 달라지는 행사도 바뀐 행사로 본다.
 * 시트에는 등록 완료인데 앱에 없으면 되돌렸거나 지운 것이라, 새 행사로 다시 넣지 않고 직접 고르게 한다
 */
export function groupOf(line: ImportLine, row: ImportRow, plan: PosterPlan): Group {
  if (line.state === 'NEW' && row.done) return 'OUT';
  if (line.state === 'NEW' || line.state === 'CHANGED') return line.state;
  if (line.state === 'SAME') return plan === 'keep' || plan === 'none' ? 'SAME' : 'CHANGED';
  return 'OUT';
}

/** 넣지 않는 까닭 */
export const REASONS: Partial<Record<ImportLine['state'], string>> = {
  PAST: '지난 행사',
  MEMBER: '회원이 이미 올린 행사',
  TAKEN_DOWN: '전에 내린 행사',
  CANCELED: '앱에서 취소한 행사',
  ERROR: '고쳐야 넣을 수 있어요',
};

/** 직접 골라야만 넣는 줄 ('넣지 않는 행사' 가운데) */
export const optional = (line: ImportLine) => line.state === 'PAST' || line.state === 'TAKEN_DOWN' || line.state === 'NEW';

/** 넣지 않는 까닭 한 줄 */
export const reasonOf = (line: ImportLine) => (line.state === 'NEW' ? '시트에는 이미 올린 행사인데 앱에 없는 행사' : REASONS[line.state]);

export type ResultRow = { row: number; title: string; /** 서울 날짜 */ date?: string; eventId?: string; ok: boolean; /** 앱에 처음 들어간 시각 */ registeredAt?: string; reason?: string };

/** 시트에 적을 결과. 앱에 있는 행은 성공, 넣으려다 못 넣은 행은 까닭. 고르지 않은 새 행사는 담지 않는다 */
export function resultsOf(rows: ImportRow[], lines: ImportLine[], rejected: Rejected[], failed: Map<number, string>): ResultRow[] {
  return [
    ...lines.flatMap((l): ResultRow[] => {
      const { row, done, event } = rows[l.index];
      if (l.state === 'NEW' && !done && !failed.has(l.index)) return [];
      const base = { row, title: event.title, date: seoulDate(event.startsAt), eventId: l.eventId };
      const reason = failed.get(l.index) ?? (l.state === 'ERROR' ? l.errors.map((e) => `${FIELDS[e.field] ?? e.field}: ${e.reason}`).join(', ') : l.eventId ? undefined : reasonOf(l));
      if (reason) return [{ ...base, ok: false, reason }];
      return l.eventId ? [{ ...base, ok: true, registeredAt: l.registeredAt }] : [];
    }),
    ...rejected.map((r) => ({ ...r, ok: false })),
  ];
}
