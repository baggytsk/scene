import { router } from 'expo-router';
import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { usePendingCounts } from '../../admin/pendingCounts';
import { useMe } from '../../auth/session';
import { signOut } from '../../auth/signOut';
import { isWeb } from '../../auth/tokens';
import { CONTACT_EMAIL, contactUs } from '../../contact';
import { useClubActivity } from '../../board/api';
import { useMyClubs } from '../../club/api';
import { roleOf } from '../../club/members';
import { useManagedRows } from '../../event/creation';
import { useHostedEvents, useMyApplications, useScrapped } from '../../event/api';
import { Avatar, Badge, Button, Empty, InfoRow, Loading, MenuCard, Screen, Section, Sheet, Text, TopBar, afterSheet } from '../../ui/kit';
import { color, space, type } from '../../ui/tokens';

/** S-50 프로필. 행사 검수 · 신고 처리는 서비스 관리자만 */
export default function My() {
  const me = useMe();
  const [busy, setBusy] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const signedIn = me.data?.status === 'ACTIVE';
  const clubs = useMyClubs(signedIn).data?.items;
  // 직접 표시한 행사는 세지 않는다
  const applied = useMyApplications('UPCOMING', signedIn).data?.pages[0]?.items.filter((a) => a.status === 'APPLIED').length;
  const scrapped = useScrapped(signedIn).size;
  const managed = useManagedRows(signedIn);
  const activity = useClubActivity(signedIn).data?.items ?? [];
  const waiting = usePendingCounts(signedIn && !!me.data?.serviceAdmin).data;
  const hosted = useHostedEvents('UPCOMING', signedIn).data?.items.length;

  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen tab>
        <TopBar title="프로필" />
        <Empty title="로그인이 필요해요" action={<Button label="로그인하기" onPress={() => router.push('/login')} />}>
          로그인하면 신청한 행사와 동아리 활동을 볼 수 있어요.
        </Empty>
      </Screen>
    );
  }

  const active = clubs?.filter((c) => c.status === 'ACTIVE') ?? [];
  const pending = clubs?.filter((c) => c.status === 'PENDING').length ?? 0;
  return (
    <Screen tab>
      <TopBar title="프로필" />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.md, paddingBottom: space.page }}>
        <Pressable accessibilityRole="button" accessibilityHint="프로필 수정" onPress={() => router.push('/me/profile')} style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg, paddingBottom: space.md }}>
          <Avatar uri={me.data.profilePhoto?.thumbUrl} name={me.data.nickname} size={64} />
          <View style={{ flex: 1, gap: 4 }}>
            <Text style={type.personName} numberOfLines={1}>
              {me.data.nickname}
            </Text>
            <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={2}>
              {(active[0] ? `${active[0].name} ${roleOf(active[0])}` : me.data.bio) || '프로필을 채워 보세요'}
            </Text>
          </View>
          <View>
            <Badge label="프로필 수정" />
          </View>
        </Pressable>
        <View>
          <Section title="내 활동" />
          <MenuCard>
            <InfoRow label="내가 신청한 행사" value={count(applied)} onPress={() => router.push('/me/applications')} />
            <InfoRow label="스크랩한 행사" value={count(scrapped)} onPress={() => router.push('/me/scraps')} />
            {managed.mine ? <InfoRow label="내가 연 행사" value={count(hosted)} onPress={() => router.push('/me/events')} /> : null}
            <InfoRow label="내 글 활동" onPress={() => router.push('/me/posts')} />
            <InfoRow label="가입 신청 현황" value={count(pending)} onPress={() => router.push('/me/clubs')} />
          </MenuCard>
        </View>
        {activity.length ? (
          <View>
            <Section title="동아리별 활동" />
            <MenuCard>
              {activity.map((a) => (
                <InfoRow key={a.clubId} label={a.name} value={`예약 ${a.upcomingReservations}, 글 ${a.posts}, 댓글 ${a.comments}`} onPress={() => router.push(`/clubs/${a.clubId}/activity`)} />
              ))}
            </MenuCard>
          </View>
        ) : null}
        {me.data.serviceAdmin ? (
          <View>
            <Section title="서비스 관리" />
            <MenuCard>
              <InfoRow label="행사 검수" value={count(waiting?.reviews)} onPress={() => router.push('/admin/reviews')} />
              <InfoRow label="신고 처리" value={count(waiting?.reports)} onPress={() => router.push('/admin/reports')} />
              <InfoRow label="서비스 공지 쓰기" onPress={() => router.push('/admin/notices/new')} />
              <InfoRow label="동아리 소유자 바꾸기" onPress={() => router.push('/admin/owner-recovery')} />
              <InfoRow label="서비스 관리자" onPress={() => router.push('/admin/admins')} />
              <InfoRow label="서비스 지표" onPress={() => router.push('/admin/metrics')} />
              {isWeb ? <InfoRow label="행사 일괄 등록" onPress={() => router.push('/admin/import')} /> : null}
            </MenuCard>
          </View>
        ) : null}
        <View>
          <Section title="설정" />
          <MenuCard>
            <InfoRow label="알림 설정" value={isWeb || me.data.pushEnabled ? undefined : '꺼짐'} onPress={() => router.push('/me/notifications')} />
            {active.length && !isWeb ? <InfoRow label="홈 바로가기 설정" onPress={() => router.push('/me/shortcut')} /> : null}
            <InfoRow label="차단 목록" onPress={() => router.push('/me/blocks')} />
            <InfoRow label="문의하기" value={CONTACT_EMAIL} onPress={() => contactUs('SCENE 문의')} />
            <InfoRow label="약관, 정책" onPress={() => router.push('/me/policies')} />
          </MenuCard>
        </View>
        <View style={{ flexDirection: 'row' }}>
          <View style={{ flex: 1 }}>
            <Button variant="plain" label="로그아웃" onPress={() => setLeaving(true)} busy={busy} />
          </View>
          {me.data.status === 'ACTIVE' ? (
            <View style={{ flex: 1 }}>
              <Button variant="plain" label="회원 탈퇴" onPress={() => router.push('/me/withdraw')} />
            </View>
          ) : null}
        </View>
      </ScrollView>
      {leaving ? (
        <Sheet title="로그아웃할까요?" message="다시 로그인하면 신청과 동아리 활동을 이어서 볼 수 있어요." onClose={() => setLeaving(false)}>
          <Button
            label="로그아웃하기"
            onPress={() => {
              setLeaving(false);
              setBusy(true);
              afterSheet(() => void signOut());
            }}
          />
          <Button variant="plain" label="계속 이용하기" onPress={() => setLeaving(false)} />
        </Sheet>
      ) : null}
    </Screen>
  );
}

/** 0이면 적지 않는다 */
const count = (n: number | undefined) => (n ? `${n}건` : undefined);
