import { GENRES } from '../club/codes';
import type { EventDetail, FormRequest } from './api';
import type { EventKind } from './codes';

type QuestionDraft = FormRequest['questions'][number];

const short = (label: string, required = true): QuestionDraft => ({ kind: 'SHORT', label, required });
const choice = (label: string, options: string[], required = true): QuestionDraft => ({ kind: 'CHOICE', label, options, required });

const NAME = short('댄서네임');
const CAREER = short('댄스 경력');
const YEAR = short('입부년도');
const SIDE = choice('YB / OB', ['YB', 'OB']);
const AFTER = choice('뒤풀이 참가', ['참가', '불참']);

/** 행사 장르가 둘 이상이면 고르기, 아니면 직접 적기 */
const genre = (event: Pick<EventDetail, 'genres'>) =>
  event.genres.length > 1 && !event.genres.includes('ALL') ? choice('참가 장르', event.genres.map((g) => GENRES[g])) : short('참가 장르');

/** 자주 쓰는 질문 */
export const commonQuestions = (event: Pick<EventDetail, 'genres'>): QuestionDraft[] => [NAME, YEAR, CAREER, genre(event), SIDE, AFTER];

/** 첫 형태의 예시 (FN-10): 종류 이름과 질문. 저장된 양식이 없을 때만 채운다 */
export function templateOf(event: Pick<EventDetail, 'kinds' | 'genres'>): { tickets: string[]; questions: QuestionDraft[] } {
  const templates: Record<EventKind, { tickets: string[]; questions: QuestionDraft[] }> = {
    BATTLE: { tickets: ['참가', '관람'], questions: [NAME, YEAR, genre(event), SIDE] },
    COMPETITION: { tickets: ['참가', '관람'], questions: [NAME, YEAR, genre(event)] },
    WORKSHOP: { tickets: ['참가'], questions: [NAME, CAREER] },
    CLASS: { tickets: ['수강'], questions: [NAME, CAREER] },
    SHOWCASE: { tickets: ['관람'], questions: [] },
    REGULAR_SHOW: { tickets: ['관람'], questions: [] },
    PARTY: { tickets: ['참가'], questions: [AFTER] },
    MEETUP: { tickets: ['참가'], questions: [AFTER] },
  };
  return templates[event.kinds[0]];
}
