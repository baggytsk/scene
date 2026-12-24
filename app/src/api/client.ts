import createClient from 'openapi-fetch';
import { API_URL } from '../config';
import { sessionEnded } from '../auth/signOut';
import { currentAccessToken, hasStoredRefresh, isWeb, refreshOnce } from '../auth/tokens';
import { readProblem } from './errors';
import type { paths } from './schema';

/**
 * 모든 서버 호출이 지나는 fetch. 앱은 Bearer를 붙이고, 웹은 쿠키를 싣는다.
 * 401 TOKEN_EXPIRED면 refresh 한 번 뒤 같은 요청을 다시 보낸다. 그래도 401이면 세션이 끝난 것이다 (이용 정지 등).
 */
export async function authFetch(input: Request): Promise<Response> {
  const retry = input.clone();
  if (!isWeb && currentAccessToken() == null && (await hasStoredRefresh())) {
    await refreshOnce();
  }
  let response = await fetch(withAuth(input));
  if (response.status === 401 && (await readProblem(response)).code === 'TOKEN_EXPIRED' && (await refreshOnce())) {
    response = await fetch(withAuth(retry));
  }
  // 로그인 · 가입의 401은 세션과 상관없는 거절이다
  if (response.status === 401 && !new URL(input.url).pathname.startsWith('/auth/')) {
    await sessionEnded();
  }
  return response;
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
