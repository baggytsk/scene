import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMyClubs } from '../../club/api';
import { newPostsText, roleOf } from '../../club/members';
import { clubPlace } from '../../club/codes';
import { ListLoading } from '../../ui/blocks';
import { Badge, Button, ErrorState, Header, Loading, Row, Screen, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** S-34B 내 동아리 전환. clubId: 지금 보던 동아리 */
export default function SwitchClub() {
  const { clubId } = useLocalSearchParams<{ clubId?: string }>();
  const me = useMe();
  const mine = useMyClubs(!!me.data);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return (
    <Screen>
      <Header title="내 동아리" />
      {mine.isPending ? (
        <ListLoading what="동아리를" />
      ) : !mine.data ? (
        <ErrorState message={messageOf(mine.error)} onRetry={() => void mine.refetch()} />
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <View>
            <Section title="가입한 동아리" />
            {(mine.data.items ?? [])
              .filter((c) => c.status !== 'INACTIVE')
              .map((c) => {
                const place = clubPlace(c);
                return c.status === 'PENDING' ? (
                  <Row key={c.clubId} title={c.name} sub={`${place}, 운영진 확인 중`} right={<Badge label="승인 대기" />} onPress={() => router.push(`/clubs/${c.clubId}`)} />
                ) : (
                  <Row
                    key={c.clubId}
                    title={c.name}
                    sub={[place, roleOf(c), newPostsText(c)].filter(Boolean).join(', ')}
                    right={c.clubId === clubId ? undefined : <Badge label="전환" />}
                    onPress={() => router.dismissTo(`/club?clubId=${c.clubId}`)}
                  />
                );
              })}
          </View>
          <View>
            <Button variant="secondary" label="다른 동아리 찾기" onPress={() => router.push('/clubs')} />
            <Button variant="plain" label="동아리 만들기" onPress={() => router.push('/clubs/new')} />
          </View>
        </ScrollView>
      )}
    </Screen>
  );
}
