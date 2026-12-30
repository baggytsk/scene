import { Redirect } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { useMyClubs, type MyClub } from '../../club/api';
import { useResources } from '../../reservation/api';
import { saveShortcut, useSavedShortcut, type Saved } from '../../reservation/shortcut';
import { messageOf } from '../../api/errors';
import { ListLoading, RetryLine } from '../../ui/blocks';
import { ErrorState, Header, Loading, Note, Picked, Row, Screen, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';
import { ProfileShell } from '../../me/ProfileShell';
import { isWeb } from '../../auth/tokens';

/** 홈의 '동방 예약'이 여는 공간 고르기. 이 폰에만 저장한다 */
export default function Shortcut() {
  const me = useMe();
  const clubs = useMyClubs(!!me.data);
  const saved = useSavedShortcut();
  if (me.isPending || saved.isPending || (me.data && clubs.isPending)) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  if (!clubs.data) {
    // 고를 곳을 모르는 채로 정해 둔 것을 지우지 않게
    return (
      <ProfileShell><Screen wide={isWeb}>
        <Header title="홈 바로가기 설정" />
        <ErrorState title="동아리를 불러오지 못했어요" message={messageOf(clubs.error)} onRetry={() => void clubs.refetch()} />
      </Screen></ProfileShell>
    );
  }
  const active = clubs.data.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title="홈 바로가기 설정" />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <Note>홈에서 '동방 예약'을 누르면 고른 공간이 열려요. 고르지 않으면 마지막으로 예약한 곳이 열려요.</Note>
        <Row title="마지막 예약한 곳" sub="예약한 적이 없으면 가장 먼저 가입한 동아리" right={<Picked on={!saved.data} />} onPress={() => void saveShortcut(null)} />
        {active.map((c) => (
          <Spaces key={c.clubId} club={c} saved={saved.data ?? null} />
        ))}
        <Note>{isWeb ? '이 브라우저에만 저장돼요. 로그아웃하면 처음으로 돌아가요.' : '이 폰에만 저장돼요. 로그아웃하면 처음으로 돌아가요.'}</Note>
      </ScrollView>
    </Screen></ProfileShell>
  );
}

function Spaces({ club, saved }: { club: MyClub; saved: Saved | null }) {
  const spaces = useResources(club.clubId);
  const items = spaces.data?.items ?? [];
  if (spaces.data && !items.length) return null;
  return (
    <View>
      <Section title={club.name} />
      {spaces.isPending ? <ListLoading what="연습실을" /> : !spaces.data ? <RetryLine what="연습실을" onRetry={() => void spaces.refetch()} /> : null}
      {items.map((r) => (
        <Row key={r.resourceId} title={r.name} right={<Picked on={saved?.resourceId === r.resourceId} />} onPress={() => void saveShortcut({ clubId: club.clubId, resourceId: r.resourceId })} />
      ))}
    </View>
  );
}
