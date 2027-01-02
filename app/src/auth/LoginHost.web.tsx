import { useEffect, useState } from 'react';
import { KakaoMark } from '../web/Icon';
import { Dialog, toast } from '../web/dialog';
import { startKakaoLogin } from './kakao';
import { forgetReturn, onLoginNeeded } from './returnTo';

/** 웹의 로그인 안내 창. 둘러보던 화면을 떠나지 않고 로그인한다 */
export function LoginHost() {
  const [open, setOpen] = useState(false);
  useEffect(() => {
    onLoginNeeded(() => setOpen(true));
    return () => onLoginNeeded(undefined);
  }, []);
  if (!open) return null;
  const close = () => {
    setOpen(false);
    forgetReturn();
  };
  const kakao = () => {
    setOpen(false);
    void startKakaoLogin().catch(() => toast('서버에 연결하지 못했어요. 잠시 뒤 다시 해 주세요.'));
  };
  return (
    <Dialog stack title="로그인이 필요해요" message="로그인하면 보던 화면으로 바로 돌아와요." onClose={close}>
      <button className="kakao" type="button" onClick={kakao}>
        <KakaoMark />
        카카오 로그인
      </button>
      <button className="textbtn" type="button" onClick={close}>
        계속 둘러보기
      </button>
      <p className="hint">애플로 가입했다면 iPhone 앱에서 로그인해 주세요</p>
    </Dialog>
  );
}
