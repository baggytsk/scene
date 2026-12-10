/**
 * 가입 중인 값 (화면 사이에서만, 기기에 저장하지 않음).
 * 앱은 교환 응답의 가입 토큰을 여기 두고, 웹은 서버가 구운 scene_signup 쿠키를 쓰므로 토큰이 없다.
 */
export type Agreement = { type: string; version: string };

let signupToken: string | null = null;
let agreements: Agreement[] = [];

export const signupDraft = {
  start(token: string | null) {
    signupToken = token;
    agreements = [];
  },
  token: () => signupToken,
  setAgreements(value: Agreement[]) {
    agreements = value;
  },
  agreements: () => agreements,
  clear() {
    signupToken = null;
    agreements = [];
  },
};
