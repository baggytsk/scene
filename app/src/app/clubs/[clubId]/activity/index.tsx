import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { useClubActivity, useMyPosts } from '../../../../board/api';
import { postSub } from '../../../../board/labels';
import { useMyRecords } from '../../../../reservation/api';
import { STATUSES } from '../../../../reservation/codes';
import { rangeLabel } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Badge, Empty, ErrorState, Header, InfoRow, Loading, MenuCard, Row, Screen, Section, goBackOr } from '../../../../ui/kit';
import { space } from '../../../../ui/tokens';

const PREVIEW = 3;

/** 이 동아리의 내 활동: 숫자 셋과 다가오는 예약, 최근 내 글. 본인만 본다 */
export default function MyClubActivity() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const me = useMe();
  const activity = useClubActivity(!!me.data);
  const upcoming = (useMyRecords(clubId, 'UPCOMING', !!me.data).data?.items ?? []).slice(0, PREVIEW);
  const posts = (useMyPosts('WRITTEN', clubId, !!me.data).data?.pages[0]?.items ?? []).slice(0, PREVIEW);
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  const mine = activity.data?.items.find((a) => a.clubId === clubId);
  return (
    <Screen>
      <Header title="내 활동" onBack={() => goBackOr(`/club?clubId=${clubId}`)} />
      {activity.isPending ? (
        <ListLoading what="활동을" />
      ) : !activity.data ? (
        <ErrorState message={messageOf(activity.error)} onRetry={() => void activity.refetch()} />
      ) : !mine ? (
        <Empty title="부원만 볼 수 있어요">지금 활동하는 동아리의 기록만 보여요.</Empty>
      ) : (
        <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <MenuCard>
            <InfoRow label="다가오는 예약" value={`${mine.upcomingReservations}건`} onPress={() => router.push(`/clubs/${clubId}/reservations/mine`)} />
            <InfoRow label="내 글" value={`${mine.posts}개`} onPress={() => router.push(`/clubs/${clubId}/activity/posts`)} />
            <InfoRow label="내 댓글" value={`${mine.comments}개`} onPress={() => router.push(`/clubs/${clubId}/activity/comments`)} />
          </MenuCard>
          {upcoming.length ? (
            <View>
              <Section title="다가오는 예약" />
              {upcoming.map(({ reservation: r, resourceName }) => (
                <Row
                  key={r.reservationId}
                  title={[resourceName, r.memo].filter(Boolean).join(', ')}
                  sub={rangeLabel(r.startsAt, r.endsAt)}
                  right={r.status === 'PENDING' ? <Badge label={STATUSES.PENDING} /> : undefined}
                  onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
                />
              ))}
            </View>
          ) : null}
          {posts.length ? (
            <View>
              <Section title="최근 내 글" />
              {posts.map(({ post }) => (
                <Row key={post.postId} title={post.title} sub={postSub(post)} onPress={() => router.push(`/clubs/${clubId}/board/${post.postId}`)} />
              ))}
            </View>
          ) : null}
        </ScrollView>
      )}
    </Screen>
  );
}
