/** 애플 로그인은 iOS 앱에만 있다 (AppleLogin.ios.tsx). Android · 웹에서는 버튼도 안내도 그리지 않는다 */
export function AppleButton(_: { onPress: () => void; busy?: boolean }) {
  return null;
}

export function AppleBridge() {
  return null;
}

/** 실패했을 때 보여 줄 말. 성공했거나 사용자가 창을 닫았으면 없음 */
export async function startAppleLogin(): Promise<string | undefined> {
  return undefined;
}
