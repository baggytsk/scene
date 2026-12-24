import { Linking } from 'react-native';
import { notify } from './ui/kit';

export const CONTACT_EMAIL = 'we@thescene.co.kr';

/** 메일 앱을 연다. 메일 앱이 없으면 주소를 보인다 */
export function contactUs(subject: string) {
  Linking.openURL(`mailto:${CONTACT_EMAIL}?subject=${encodeURIComponent(subject)}`).catch(() => notify('메일 앱을 열지 못했어요', `${CONTACT_EMAIL}으로 보내 주세요.`));
}
