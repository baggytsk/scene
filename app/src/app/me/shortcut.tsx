import { Redirect } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { useMyClubs, type MyClub } from '../../club/api';
import { useResources } from '../../reservation/api';
import { saveShortcut, useSavedShortcut, type Saved } from '../../reservation/shortcut';
import { Header, Loading, Note, Picked, Row, Screen, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** 홈의 '동방 예약'이 여는 공간 고르기. 이 폰에만 저장한다 */
export default function Shortcut() {
  const me = useMe();
  const clubs = useMyClubs(!!me.data);
  const saved = useSavedShortcut();
  if (me.isPending || saved.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  const active = clubs.data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  return (
    <Screen>
      <Header title="동방 예약 바로가기" />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <Row title="마지막 예약한 곳" sub="예약한 적이 없으면 첫 동아리의 연습실" right={<Picked on={!saved.data} />} onPress={() => void saveShortcut(null)} />
        {active.map((c) => (
          <Spaces key={c.clubId} club={c} saved={saved.data ?? null} />
        ))}
        <Note>이 폰에만 저장돼요. 로그아웃하면 처음으로 돌아가요.</Note>
      </ScrollView>
    </Screen>
  );
}

function Spaces({ club, saved }: { club: MyClub; saved: Saved | null }) {
  const items = useResources(club.clubId).data?.items ?? [];
  if (!items.length) return null;
  return (
    <View>
      <Section title={club.name} />
      {items.map((r) => (
        <Row key={r.resourceId} title={r.name} right={<Picked on={saved?.resourceId === r.resourceId} />} onPress={() => void saveShortcut({ clubId: club.clubId, resourceId: r.resourceId })} />
      ))}
    </View>
  );
}
