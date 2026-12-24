import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { startKakaoLogin } from '../auth/kakao';
import { loginError } from '../auth/loginError';
import { forgetReturn } from '../auth/returnTo';
import { useClubSearch } from '../club/api';
import { useEventList } from '../event/api';
import { NO_FILTER } from '../event/filter';
import { todaySeoul } from '../reservation/seoul';
import { Page } from '../web/Page';

/** 웹 로그인. 애플 로그인은 iPhone 앱에만 있어 안내만 둔다 */
export default function Login() {
  const { error } = useLocalSearchParams<{ error?: string }>();
  const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState<string | undefined>();
  const events = useEventList(todaySeoul(), NO_FILTER, true).data?.pages[0]?.total;
  const clubs = useClubSearch({ q: '' }).data?.pages[0]?.total;
  const message = failed ?? loginError(error);

  const kakao = async () => {
    setBusy(true);
    setFailed(undefined);
    try {
      await startKakaoLogin();
    } catch {
      setFailed('서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.');
      setBusy(false);
    }
  };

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
        <button className="kakao" type="button" onClick={kakao} disabled={busy}>
          카카오로 시작하기
        </button>
        <div className="auth-alt">
          <button
            className="textbtn"
            type="button"
            onClick={() => {
              forgetReturn();
              router.replace('/home');
            }}
          >
            로그인 없이 둘러보기
          </button>
        </div>
        <p className="hint">애플로 가입했다면 iPhone 앱에서 로그인해 주세요</p>
        <p className="notice">신청, 가입, 댓글은 로그인 뒤에 할 수 있어요.</p>
      </div>
    </Page>
  );
}
