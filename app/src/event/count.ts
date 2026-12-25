import { useEffect } from 'react';
import { api } from '../api/client';
import { todaySeoul } from '../reservation/seoul';

/** 오늘 이미 보낸 것. 앱을 켜 둔 동안(웹은 탭마다) 같은 행사는 서울 날짜로 하루 한 번만 센다 */
const sent = new Set<string>();

/** 횟수만 세는 신호라 실패해도 알리지 않고 다시 보내지 않는다 */
function once(path: '/events/{eventId}/views' | '/events/{eventId}/link-opens', eventId: string) {
  const key = `${todaySeoul()} ${path} ${eventId}`;
  if (sent.has(key)) return;
  sent.add(key);
  api.POST(path, { params: { path: { eventId } } }).catch(() => undefined);
}

/** 행사 화면을 열었다. 공개된 행사가 화면에 나온 뒤에 (서비스 지표) */
export function useCountView(eventId: string, shown: boolean) {
  useEffect(() => {
    if (shown) once('/events/{eventId}/views', eventId);
  }, [eventId, shown]);
}

/** 앱 밖 신청 주소로 나갔다. 고르는 창 · 안내 창을 연 것은 세지 않는다 */
export const countLinkOpen = (eventId: string) => once('/events/{eventId}/link-opens', eventId);
