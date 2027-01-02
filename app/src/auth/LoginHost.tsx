import { useEffect, useState } from 'react';
import { afterSheet, Button, Sheet, notify } from '../ui/kit';
import { AppleButton, startAppleLogin } from './AppleLogin';
import { type BrowserProvider, startBrowserLogin } from './browserLogin';
import { LoginNote } from './LoginNote';
import { useGoogleLogin } from '../features';
import { forgetReturn, onLoginNeeded } from './returnTo';

/** 로그인 안내 시트 (S-10C). 루트에 하나만 둔다. 둘러보던 화면을 떠나지 않고 로그인한다 */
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
    afterSheet(() => void startBrowserLogin(provider).catch(() => notify('서버에 연결하지 못했어요', '잠시 뒤 다시 해 주세요.')));
  };
  const apple = () => {
    setOpen(false);
    afterSheet(() => void (async () => {
      const failed = await startAppleLogin();
      if (failed) {
        notify('로그인하지 못했어요', failed);
      }
    })());
  };
  return (
    <Sheet title="로그인이 필요해요" message="동아리 가입과 연습실 예약은 로그인 뒤에 할 수 있어요." onClose={close}>
      <Button variant="kakao" label="카카오 로그인" onPress={browser('kakao')} />
      {google ? <Button variant="google" label="Google로 로그인" onPress={browser('google')} /> : null}
      <AppleButton onPress={apple} />
      <LoginNote />
      <Button variant="plain" label="계속 둘러보기" onPress={close} />
    </Sheet>
  );
}
