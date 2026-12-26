import createClient from 'openapi-fetch';
import { API_URL } from '../config';
import { sessionEnded } from '../auth/signOut';
import { currentAccessToken, hasStoredRefresh, isWeb, refreshOnce } from '../auth/tokens';
import { failed, reached } from './connection';
import { readProblem } from './errors';
import type { paths } from './schema';

/**
 * 모든 서버 호출이 지나는 fetch. 앱은 Bearer를 붙이고, 웹은 쿠키를 싣는다.
 * 401 TOKEN_EXPIRED면 refresh 한 번 뒤 같은 요청을 다시 보낸다. 그래도 401이면 세션이 끝난 것이다 (이용 정지 등).
 */
export async function authFetch(input: Request): Promise<Response> {
  const retry = input.clone();
  let ended = false;
  if (!isWeb && currentAccessToken() == null && (await hasStoredRefresh())) {
    ended = !(await refreshOnce().catch((e) => {
      failed(e);
      throw e;
    }));
  }
  let sent = currentAccessToken();
  let response = await send(withAuth(input));
  if (response.status === 401 && (await readProblem(response)).code === 'TOKEN_EXPIRED' && (await refreshOnce())) {
    sent = currentAccessToken();
    response = await send(withAuth(retry));
  }
  // 로그인 · 가입의 401은 세션과 상관없는 거절이다. 누구나 보는 조회는 로그인이 거절돼도 200이라 ended도 본다
  if ((ended || response.status === 401) && !new URL(input.url).pathname.startsWith('/auth/')) {
    // 웹은 쿠키를 보냈는지 모르므로 서버가 알려 준다. 앱은 보낸 토큰이 아직 지금 것일 때만 (로그아웃한 뒤 늦게 온 거절은 지난 일)
    const rejected = response.status === 401 && (isWeb ? (await readProblem(response)).code === 'SESSION_ENDED' : sent != null && sent === currentAccessToken());
    await sessionEnded(rejected);
  }
  return response;
}

async function send(request: Request): Promise<Response> {
  try {
    const response = await fetch(request);
    reached();
    return response;
  } catch (e) {
    failed(e);
    throw e;
  }
}

function withAuth(request: Request): Request {
  const token = currentAccessToken();
  if (isWeb || token == null) {
    return request;
  }
  const headers = new Headers(request.headers);
  headers.set('Authorization', `Bearer ${token}`);
  return new Request(request, { headers });
}

export const api = createClient<paths>({
  baseUrl: API_URL,
  fetch: authFetch,
  credentials: isWeb ? 'include' : 'omit',
});
