import { FlatList } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { usePastMembers, useRoles } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { roleName } from '../../../../club/members';
import { monthDay, seoulDate } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Empty, ErrorState, Note, Row } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

const day = (iso: string) => `${Number(seoulDate(iso).slice(0, 4))}년 ${monthDay(seoulDate(iso))}`;

/** 지난 부원. 나갔는지 내보냈는지는 여기 적지 않는다 (기록 화면에 있다) */
export default function PastMembers() {
  const { clubId, club, perms } = useManaged();
  const past = usePastMembers(clubId, perms.has('MEMBER_MANAGE'));
  const items = past.data?.pages.flatMap((p) => p.items ?? []) ?? [];
  // 응답에는 나갈 때의 역할 이름만 있다: 지금 운영진 역할의 이름이면 부원 목록과 같은 말로 적는다
  const staff = useRoles(clubId, perms.has('MEMBER_MANAGE')).data?.items?.find((r) => r.staff);
  const roleText = (name?: string) => (staff && name === staff.name ? roleName(staff) : name);
  return (
    <ManageScreen title="지난 부원" club={club} need="MEMBER_MANAGE">
      {past.isPending ? (
        <ListLoading what="지난 부원을" />
      ) : !past.data ? (
        <ErrorState message={messageOf(past.error)} onRetry={() => void past.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(m) => `${m.userId}${m.endedAt}`}
          renderItem={({ item }) => <Row title={item.nickname} subLines={2} sub={[roleText(item.roleName), item.joinedAt ? `${day(item.joinedAt)}부터 ${day(item.endedAt)}까지` : `${day(item.endedAt)}까지`].filter(Boolean).join(', ')} lines={2} />}
          ListEmptyComponent={<Empty title="지난 부원이 없어요" />}
          ListFooterComponent={items.length ? <Note>마지막으로 활동한 기간이에요. 서비스에서 탈퇴한 사람은 보이지 않아요.</Note> : undefined}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          onEndReached={() => {
            if (past.hasNextPage && !past.isFetchingNextPage) void past.fetchNextPage();
          }}
        />
      )}
    </ManageScreen>
  );
}
