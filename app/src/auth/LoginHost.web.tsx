import { useEffect, useState } from 'react';
import { GoogleMark, KakaoMark } from '../web/Icon';
import { Dialog, toast } from '../web/dialog';
import { type BrowserProvider, startBrowserLogin } from './browserLogin';
import { useGoogleLogin } from '../features';
import { forgetReturn, onLoginNeeded } from './returnTo';

/** 웹의 로그인 안내 창. 둘러보던 화면을 떠나지 않고 로그인한다 */
export function LoginHost() {
  const [open, setOpen] = useState(false);
  const google = useGoogleLogin();
  useEffect(() => {
    onLoginNeeded(() => setOpen(true));
    return () => onLoginNeeded(undefined);
  }, []);
  if (!open) return null;
  const close = () => {
    setOpen(false);
    forgetReturn();
  };
  const browser = (provider: BrowserProvider) => () => {
    setOpen(false);
    void startBrowserLogin(provider).catch(() => toast('서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.'));
  };
  return (
    <Dialog stack title="로그인이 필요해요" message="로그인하면 보던 화면으로 바로 돌아와요." onClose={close}>
      <button className="kakao" type="button" onClick={browser('kakao')}>
        <KakaoMark />
        카카오 로그인
      </button>
      {google ? (
        <button className="google" type="button" onClick={browser('google')}>
          <GoogleMark />
          Google로 로그인
        </button>
      ) : null}
      <button className="textbtn" type="button" onClick={close}>
        계속 둘러보기
      </button>
      <p className="hint">
        {google ? (
          <>
            로그인 방법마다 계정이 따로 만들어져요.
            <br />
          </>
        ) : null}
        애플로 가입했다면 iPhone 앱에서 로그인해 주세요.
      </p>
    </Dialog>
  );
}
