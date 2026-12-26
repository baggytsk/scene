/**
 * 가입 중인 값 (화면 사이에서만, 기기에 저장하지 않음).
 * 앱은 교환 응답의 가입 토큰을 여기 두고, 웹은 서버가 구운 scene_signup 쿠키를 쓰므로 토큰이 없다.
 */
export type Agreement = { type: string; version: string };

let signupToken: string | null = null;
let agreements: Agreement[] = [];
let deadlineAlert = false;

export const signupDraft = {
  start(token: string | null) {
    signupToken = token;
    agreements = [];
    deadlineAlert = false;
  },
  token: () => signupToken,
  setAgreements(value: Agreement[]) {
    agreements = value;
  },
  agreements: () => agreements,
  /** 약관이 아니라 알림 설정이라 동의 목록에 섞지 않는다 */
  setDeadlineAlert(on: boolean) {
    deadlineAlert = on;
  },
  deadlineAlert: () => deadlineAlert,
  clear() {
    signupToken = null;
    agreements = [];
    deadlineAlert = false;
  },
};
