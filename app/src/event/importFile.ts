import type { components } from '../api/schema';
import { GENRES, REGIONS, type Genre, type Region } from '../club/codes';
import { eventLabel } from '../reservation/seoul';
import { APPLY_METHODS, EVENT_KINDS, type ApplyMethod, type EventKind } from './codes';
import type { EventBody } from './api';

export type ImportLine = components['schemas']['ImportLine'];
export type ImportBatch = components['schemas']['ImportBatch'];

/** 등록 파일 한 줄. 행사 시트를 바꾸는 명령이 만든다 */
export type ImportRow = {
  /** 시트의 행 번호 */
  row: number;
  /** 시트의 등록 판단이 이미 '등록 완료' */
  done?: boolean;
  /** 포스터 파일 이름 */
  poster?: string;
  /** 사람이 한 번 볼 것 */
  look?: string[];
  event: EventBody;
};

/** 변환할 때 걸려 넣을 수 없는 행 */
export type Rejected = { row: number; title: string; reason: string };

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
  title: '행사명', kind: '형태', genres: '장르', startsAt: '시작', endsAt: '끝', timeKnown: '아는 시각', region: '지역', placeName: '장소',
  address: '주소', hostName: '주최', paid: '참가비', priceNote: '가격 글', applyMethod: '신청 방식', externalUrl: '신청 링크',
  externalClosesAt: '신청 마감', onsiteAlso: '현장 신청', instagramUrl: '인스타그램', description: '설명', lineup: '라인업',
  eligibility: '참가 자격', notes: '유의사항', source: '출처', 'source.hostName': '주최', 'source.priceNote': '가격 글',
};

const TIMES: Record<string, string> = { FULL: '시작과 끝', START_ONLY: '시작만', DATE_ONLY: '날짜만' };

/** 달라진 칸의 값을 사람이 읽는 글자로 */
export function valueLabel(field: string, value: string | undefined): string {
  if (value == null || value === '') return field === 'genres' ? '모든 장르' : '없음';
  switch (field) {
    case 'kind':
      return EVENT_KINDS[value as EventKind];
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
    case 'onsiteAlso':
      return value === 'true' ? '가능' : '안 됨';
    default:
      return value;
  }
}

export type Group = 'NEW' | 'CHANGED' | 'SAME' | 'OUT';

/**
 * 화면의 네 묶음. 포스터만 새로 생긴 행사도 바뀐 행사로 본다.
 * 시트에는 등록 완료인데 앱에 없으면 되돌렸거나 지운 것이라, 새 행사로 다시 넣지 않고 직접 고르게 한다
 */
export function groupOf(line: ImportLine, row: ImportRow, hasFile: boolean): Group {
  if (line.state === 'NEW' && row.done) return 'OUT';
  if (line.state === 'NEW' || line.state === 'CHANGED') return line.state;
  if (line.state === 'SAME') return !line.hasPoster && hasFile ? 'CHANGED' : 'SAME';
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
export const reasonOf = (line: ImportLine) => (line.state === 'NEW' ? '시트에는 등록 완료인데 앱에 없는 행사' : REASONS[line.state]);

export type ResultRow = { row: number; title: string; ok: boolean; /** 앱에 처음 들어간 시각 */ registeredAt?: string; reason?: string };

/** 시트에 적을 결과. 앱에 있는 행은 성공, 넣으려다 못 넣은 행은 까닭. 고르지 않은 새 행사는 담지 않는다 */
export function resultsOf(rows: ImportRow[], lines: ImportLine[], rejected: Rejected[], failed: Map<number, string>): ResultRow[] {
  return [
    ...lines.flatMap((l): ResultRow[] => {
      const { row, event } = rows[l.index];
      const base = { row, title: event.title };
      const reason = failed.get(l.index) ?? (l.state === 'ERROR' ? l.errors.map((e) => `${FIELDS[e.field] ?? e.field}: ${e.reason}`).join(', ') : l.eventId ? undefined : reasonOf(l));
      if (reason) return [{ ...base, ok: false, reason }];
      return l.eventId ? [{ ...base, ok: true, registeredAt: l.registeredAt }] : [];
    }),
    ...rejected.map((r) => ({ ...r, ok: false })),
  ];
}
