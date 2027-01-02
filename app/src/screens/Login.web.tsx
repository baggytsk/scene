import { router, useLocalSearchParams } from 'expo-router';
import { useEffect, useState } from 'react';
import { type BrowserProvider, startBrowserLogin } from '../auth/browserLogin';
import { loginError } from '../auth/loginError';
import { forgetReturn, hasReturn, touchReturn } from '../auth/returnTo';
import { useClubSearch } from '../club/api';
import { useEventList } from '../event/api';
import { useGoogleLogin } from '../features';
import { NO_FILTER } from '../event/filter';
import { todaySeoul } from '../reservation/seoul';
import { CONTACT_EMAIL } from '../contact';
import { GoogleMark, KakaoMark } from '../web/Icon';
import { Page } from '../web/Page';

/** 웹 로그인. 애플 로그인은 iPhone 앱에만 있어 안내만 둔다 */
export default function Login() {
  const { error, expired } = useLocalSearchParams<{ error?: string; expired?: string }>();
  const [ended, setEnded] = useState(expired === '1');
  // 이미 로그인 화면에 있을 때 끊긴 것도 알린다
  useEffect(() => {
    if (expired === '1') setEnded(true);
  }, [expired]);
  const google = useGoogleLogin();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<string | undefined>();
  const events = useEventList(todaySeoul(), NO_FILTER, true).data?.pages[0]?.total;
  const clubs = useClubSearch({ q: '' }).data?.pages[0]?.total;
  const message = failed ?? loginError(error);

  const login = async (provider: BrowserProvider) => {
    setBusy(true);
    setFailed(undefined);
    try {
      await startBrowserLogin(provider);
    } catch {
      setFailed('서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.');
      setBusy(false);
    }
  };

  const look = () => {
    forgetReturn();
    router.replace('/home');
  };

  if (ended) {
    return (
      <Page title="로그인">
        <div className="panel auth">
          <h1>다시 로그인해 주세요</h1>
          <p className="lead">{hasReturn() ? '로그인이 풀렸어요. 로그인하면 보던 화면으로 돌아가요.' : '로그인이 풀렸어요.'}</p>
          <button
            className="primary"
            type="button"
            onClick={() => {
              touchReturn();
              setEnded(false);
            }}
          >
            로그인하기
          </button>
          <div className="auth-alt">
            <button className="textbtn" type="button" onClick={look}>
              로그인 없이 둘러보기
            </button>
          </div>
        </div>
      </Page>
    );
  }

  return (
    <Page title="로그인">
      <div className="panel auth">
        <h1 className="logo-big">SCENE</h1>
        <p className="lead">
          대학 스트릿댄스 행사와 동아리를 한곳에서 봐요.
          {events != null && clubs != null ? (
            <>
              <br />
              {`지금 행사 ${events}개와 동아리 ${clubs}개를 로그인 없이 볼 수 있어요.`}
            </>
          ) : null}
        </p>
        {message ? (
          <p className="error" role="alert">
            {message}
          </p>
        ) : null}
        <button className="kakao" type="button" onClick={() => login('kakao')} disabled={busy}>
          <KakaoMark />
          카카오 로그인
        </button>
        {google ? (
          <button className="google" type="button" onClick={() => login('google')} disabled={busy}>
            <GoogleMark />
            Google로 로그인
          </button>
        ) : null}
        <div className="auth-alt">
          <button className="textbtn" type="button" onClick={look}>
            로그인 없이 둘러보기
          </button>
        </div>
        <p className="hint">
          {google ? (
            <>
              로그인 방법마다 계정이 따로 만들어져요.
              <br />
            </>
          ) : null}
          애플로 가입했다면 iPhone 앱에서 로그인해 주세요.
        </p>
        {message ? (
          <p className="hint">
            로그인이 계속 안 되면{' '}
            <a href={`mailto:${CONTACT_EMAIL}?subject=${encodeURIComponent('SCENE 로그인 실패 문의')}`}>로그인 실패 문의</a>로 알려 주세요.
          </p>
        ) : null}
        <p className="notice">신청, 가입, 댓글은 로그인 뒤에 할 수 있어요.</p>
      </div>
    </Page>
  );
}
