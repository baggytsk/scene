import type { components } from './schema';

/** 서버 에러 본문 (RFC 9457 + code). 화면 문구는 서버 detail을 그대로 쓴다 */
export type Problem = {
  status: number;
  code: string;
  detail?: string;
  errors?: { field: string; reason: string }[];
};

export class ApiError extends Error {
  constructor(readonly problem: Problem) {
    super(problem.detail ?? problem.code);
  }

  get code() {
    return this.problem.code;
  }

  /** 칸 하나의 입력 오류 (VALIDATION_FAILED의 errors) */
  fieldError(field: string): string | undefined {
    return this.problem.errors?.find((e) => e.field === field)?.reason;
  }
}

/** 화면이 글을 그대로 보이는 오류 (서버가 아니라 앱이 정한 말) */
export class ShownError extends Error {}

export async function readProblem(response: Response): Promise<Problem> {
  try {
    const body = await response.clone().json();
    if (body && typeof body.code === 'string') {
      return { ...body, status: response.status };
    }
  } catch {
    // JSON이 아닌 응답 (프록시 오류 등)
  }
  return { status: response.status, code: response.status >= 500 ? 'INTERNAL_ERROR' : 'MALFORMED_REQUEST' };
}

/** 서버의 금칙어 문구 (CleanText) */
const BLOCKED_WORD = '쓸 수 없는 표현이 있어요.';

/** 사람에게 보일 한 줄 */
export function messageOf(error: unknown): string {
  if (error instanceof ApiError) {
    // 칸 옆에 오류를 보이지 않는 화면에서도 까닭을 알 수 있게
    return error.problem.errors?.some((e) => e.reason === BLOCKED_WORD) ? `${BLOCKED_WORD} 고친 뒤 다시 해 주세요.` : error.message;
  }
  if (error instanceof ShownError) {
    return error.message;
  }
  return '서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.';
}

/** openapi-fetch가 이미 읽은 에러 본문으로 (응답 본문은 다시 읽을 수 없다) */
export function apiError(error: unknown, response: Response): ApiError {
  const body = error as Partial<Problem> | undefined;
  if (body && typeof body.code === 'string') {
    return new ApiError({ ...body, code: body.code, status: response.status });
  }
  return new ApiError({ status: response.status, code: response.status >= 500 ? 'INTERNAL_ERROR' : 'MALFORMED_REQUEST' });
}

type Overlap = components['schemas']['ReservationView'];

/** 409 BLOCK_OVERLAPS의 겹치는 예약 (런타임엔 본문 그대로 남지만 Problem 타입에 없다) */
export function overlapsOf(error: unknown): Overlap[] {
  if (error instanceof ApiError && error.code === 'BLOCK_OVERLAPS') {
    const list = (error.problem as { reservations?: unknown }).reservations;
    return Array.isArray(list) ? (list as Overlap[]) : [];
  }
  return [];
}

/** 409 CLUB_NAME_CHANGE_TOO_SOON의 다시 바꿀 수 있는 때 */
export function changeableAtOf(error: unknown): string | undefined {
  const at = error instanceof ApiError && error.code === 'CLUB_NAME_CHANGE_TOO_SOON' ? (error.problem as { changeableAt?: unknown }).changeableAt : undefined;
  return typeof at === 'string' ? at : undefined;
}

/** 409 RECURRENCE_OVERLAPS의 겹치는 날 */
export function occurrencesOf(error: unknown): { date: string; reservations: Overlap[] }[] {
  if (error instanceof ApiError && error.code === 'RECURRENCE_OVERLAPS') {
    const list = (error.problem as { occurrences?: unknown }).occurrences;
    return Array.isArray(list) ? (list as { date: string; reservations: Overlap[] }[]) : [];
  }
  return [];
}
