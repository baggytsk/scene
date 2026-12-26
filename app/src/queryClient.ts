import { QueryClient } from '@tanstack/react-query';

export const queryClient = new QueryClient({
  defaultOptions: { queries: { retry: 1 } },
});

/** 내 정보(['me'])를 뺀 나머지. 누가 로그인했는지는 지우지 않고 그 사람의 자료만 바꿀 때 */
export const exceptMe = { predicate: (q: { queryKey: readonly unknown[] }) => !(q.queryKey.length === 1 && q.queryKey[0] === 'me') };

/**
 * 로그아웃한 뒤 앞 회원의 자료를 비운다. 화면을 옮긴 뒤 부른다.
 * 루트에 늘 떠 있는 것(기기 등록 · 탈퇴 대기)은 clear()만으로는 회원이 바뀐 것을 모르므로 먼저 '없음'을 알린다
 */
export function forgetMember() {
  queryClient.setQueryData(['me'], null);
  queryClient.clear();
}
