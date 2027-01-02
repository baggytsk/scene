import { useQuery } from '@tanstack/react-query';
import { api } from '../api/client';
import { unwrap } from '../club/api';
import { useFeatures } from '../features';
import { eventKeys } from './api';

/**
 * 회원이 행사를 새로 올릴 수 있는가. 켤 때 한 번 읽는다. 못 읽으면 on도 off도 아니다:
 * 등록 버튼은 on일 때만 그리고, 이미 연 행사를 고치는 화면은 off일 때만 줄인다 (마지막에는 서버가 막는다)
 */
export function useEventCreation() {
  const query = useFeatures();
  return { on: query.data?.eventCreation === true, off: query.data?.eventCreation === false, isPending: query.isPending };
}

/**
 * '내가 연 행사' · '동아리 행사' 줄을 보일지. 만들기를 꺼 두면 이미 연 행사가 있을 때만 보인다.
 * 읽는 중에는 숨기고, 못 읽으면 보인다 (이미 연 행사로 가는 길을 끊지 않게)
 */
export function useManagedRows(enabled: boolean) {
  const creation = useEventCreation();
  const query = useQuery({ queryKey: eventKeys.managed, queryFn: () => unwrap(api.GET('/me/events/managed')), enabled });
  const all = creation.on || query.isError;
  return {
    mine: all || !!query.data?.personal || !!query.data?.clubIds.length,
    ofClub: (clubId: string) => all || !!query.data?.clubIds.includes(clubId),
  };
}
