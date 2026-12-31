import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { Pressable, ScrollView, StyleSheet, View, useWindowDimensions } from 'react-native'; 
import { messageOf } from '../../../../api/errors';
import { useMe } from '../../../../auth/session';
import { isWeb } from '../../../../auth/tokens';
import { useClubActivity, useMyPosts } from '../../../../board/api';
import { PostRow } from '../../../../board/PostRow';
import { useMyClubs } from '../../../../club/api';
import { ClubRow } from '../../../../club/ClubRow';
import { clubPlace } from '../../../../club/codes';
import { LeaveRow } from '../../../../club/LeaveRow';
import { roleOf } from '../../../../club/members';
import { useMyRecords } from '../../../../reservation/api';
import { STATUSES } from '../../../../reservation/codes';
import { soonLabel } from '../../../../reservation/seoul';
import { Finished, ListLoading, MenuRow } from '../../../../ui/blocks';
import { ErrorState, Header, Loading, Screen, Section, Text, goBackOr } from '../../../../ui/kit';
import { color, radius, size, space, type } from '../../../../ui/tokens';

const PREVIEW = 3;

/** S-34I 이 동아리의 내 활동: 숫자 셋, 다가오는 예약, 최근 내 글, 내 프로필과 나가기. 본인만 본다 */
export default function MyClubActivity() {
  const windowWidth = useWindowDimensions().width;
  const columns = isWeb && windowWidth > 1023;
  const { clubId } = useLocalSearchParams<{ clubId: string }>(); 
  const me = useMe();
  const activity = useClubActivity(!!me.data);
  const club = useMyClubs(!!me.data).data?.items?.find((c) => c.clubId === clubId && c.status === 'ACTIVE');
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
        <Finished icon="lock" title="부원만 볼 수 있어요">
          지금 활동하는 동아리의 기록만 보여요.
        </Finished>
      ) : (
        <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          {club ? <ClubRow name={club.name} photo={club.coverThumbUrl} sub={[clubPlace(club), roleOf(club), club.nickname].filter(Boolean).join(', ')} /> : null}
          <View style={styles.counts}>
            {/* 웹 내 활동은 쓴 글, 쓴 댓글, 좋아요한 게시글 셋이다. 내 예약은 연습실 예약에서 본다 */}
            {isWeb ? null : <Count label="내 예약" n={mine.upcomingReservations} onPress={() => router.push(`/clubs/${clubId}/reservations/mine`)} />}
            <Count label={isWeb ? '쓴 글' : '내 글'} n={mine.posts} onPress={() => router.push(`/clubs/${clubId}/activity/posts`)} />
            <Count label={isWeb ? '쓴 댓글' : '내 댓글'} n={mine.comments} onPress={() => router.push(`/clubs/${clubId}/activity/comments`)} />
            {isWeb ? <Count label="좋아요한 게시글" n={(mine as { likedPosts?: number }).likedPosts ?? 0} onPress={() => router.push(`/clubs/${clubId}/activity/liked`)} /> : null}
          </View>
          <View style={columns ? { flexDirection: 'row', alignItems: 'flex-start', gap: space.xxl } : { gap: space.lg }}>
          {upcoming.length ? (
            <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
              <Section title="다가오는 예약" /> 
              {upcoming.map(({ reservation: r, resourceName }, i) => (
                <MenuRow
                  key={r.reservationId}
                  last={i === upcoming.length - 1}
                  icon="events"
                  title={[soonLabel(r.startsAt), r.memo].filter(Boolean).join(' ')}
                  sub={resourceName}
                  badge={r.status === 'PENDING' ? STATUSES.PENDING : '예약 확정'}
                  tone={r.status === 'PENDING' ? undefined : 'applied'}
                  right={null}
                  onPress={() => router.push(`/clubs/${clubId}/reservations/${r.reservationId}`)}
                />
              ))}
            </View>
          ) : null}
          {posts.length ? (
            <View style={columns ? { flex: 1, minWidth: 0 } : undefined}>
              <Section title="최근 내 글" />
              {posts.map(({ post }) => (
                <PostRow key={post.postId} clubId={clubId} post={post} />
              ))}
            </View>
          ) : null}
          </View> 
          <View>
            <Section title="이 동아리에서" />
            <MenuRow icon="my" title="동아리 프로필" sub="닉네임, 기수, 한 줄 소개" onPress={() => router.push(`/clubs/${clubId}/me`)} />
            <MenuRow last={!club || club.owner} icon="landmark" title="동아리 소개 보기" onPress={() => router.push(`/clubs/${clubId}`)} />
            {club && !club.owner ? <LeaveRow clubId={clubId} /> : null}
          </View>
        </ScrollView>
      )}
    </Screen>
  );
}

function Count({ label, n, onPress }: { label: string; n: number; onPress: () => void }) {
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={`${label} ${n}개`} onPress={onPress} style={({ pressed }) => [styles.count, pressed && { opacity: 0.7 }]}>
      <Text style={type.number}>{String(n)}</Text>
      <Text style={[type.tinySub, { color: color.sub, textAlign: 'center' }]}>{label}</Text>
    </Pressable>
  );
}

const styles = StyleSheet.create({
  counts: { flexDirection: 'row', borderRadius: radius.xl, backgroundColor: color.surface, paddingVertical: space.sm },
  count: { flex: 1, minHeight: size.touch, alignItems: 'center', justifyContent: 'center', gap: 2, paddingVertical: space.sm },
});
