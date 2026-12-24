const ERRORS: Record<string, string> = {
  SIGNUP_EXPIRED: '가입 시간이 지났어요. 다시 로그인해 주세요.',
  ALREADY_SIGNED_UP: '이미 가입한 계정이에요. 다시 로그인해 주세요.',
};

/** 로그인 화면으로 돌아올 때 주소에 붙는 error → 보일 말 */
export const loginError = (error: string | undefined) => (error ? (ERRORS[error] ?? '로그인하지 못했어요. 다시 해 주세요.') : undefined);
