import { Redirect, useLocalSearchParams } from 'expo-router';
import { useEffect } from 'react';
import { handleAppRedirect } from '../auth/browserLogin';
import { APP_REDIRECT } from '../config';
import { isWeb } from '../auth/tokens';
import { Loading } from '../ui/kit';

/**
 * 앱 주소 scene://auth?code=…(개발 빌드는 scene-dev://) 를 받는 곳. 카톡 앱을 거쳐 딥링크로 돌아오면 여기로 온다.
 * 인증 창 결과로 먼저 처리됐으면 같은 code라 다시 교환하지 않는다.
 */
export default function AuthRedirect() {
  const { code, error } = useLocalSearchParams<{ code?: string; error?: string }>();

  useEffect(() => {
    if (isWeb) {
      return;
    }
    const query = code ? `code=${encodeURIComponent(code)}` : `error=${encodeURIComponent(error ?? 'LOGIN_FAILED')}`;
    handleAppRedirect(`${APP_REDIRECT}?${query}`).catch(() => undefined);
  }, [code, error]);

  return isWeb ? <Redirect href="/login" /> : <Loading />;
}
