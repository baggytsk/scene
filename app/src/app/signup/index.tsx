import { Redirect } from 'expo-router';
import { forgetExpired } from '../../auth/returnTo';
import { signupDraft } from '../../auth/signupDraft';
import { isWeb } from '../../auth/tokens';

/** 서버가 웹 가입을 /signup으로 보낸다 (가입 토큰은 쿠키). 앱은 교환에서 받은 토큰이 있어야 한다 */
export default function SignupStart() {
  forgetExpired();
  if (isWeb) {
    signupDraft.start(null);
  } else if (!signupDraft.token()) {
    return <Redirect href={{ pathname: '/login', params: { error: 'SIGNUP_EXPIRED' } }} />;
  }
  return <Redirect href="/signup/terms" />;
}
