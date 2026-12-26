import { router } from 'expo-router';
import { useState } from 'react';
import { Pressable, ScrollView, View } from 'react-native';
import { useMe } from '../../auth/session';
import { signOut } from '../../auth/signOut';
import { isWeb } from '../../auth/tokens';
import { CONTACT_EMAIL, contactUs } from '../../contact';
import { useClubActivity } from '../../board/api';
import { useMyClubs } from '../../club/api';
import { roleOf } from '../../club/members';
import { useManagedRows } from '../../event/creation';
import { useHostedEvents, useMyApplications, useScrapped } from '../../event/api';
import { usePushSetting } from '../../notification/api';
import { enableOnDevice } from '../../notification/push';
import { Avatar, Badge, Button, Empty, ErrorText, InfoRow, Loading, MenuCard, Screen, Section, Sheet, SwitchRow, Text, TopBar, afterSheet } from '../../ui/kit';
import { color, space, type } from '../../ui/tokens';
import { messageOf } from '../../api/errors';

const STATUS: Record<string, string> = {
  WITHDRAWAL_PENDING: '탈퇴 대기 중인 계정이에요',
};

/** S-50 프로필. 행사 검수 · 신고 처리는 서비스 관리자만 */
export default function My() {
  const me = useMe();
  const [busy, setBusy] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const pushSetting = usePushSetting();
  const clubs = useMyClubs(!!me.data).data?.items;
  // 직접 표시한 행사는 세지 않는다
  const applied = useMyApplications('UPCOMING', !!me.data).data?.pages[0]?.items.filter((a) => a.status === 'APPLIED').length;
  const scrapped = useScrapped(!!me.data).size;
  const managed = useManagedRows(!!me.data);
  const activity = useClubActivity(!!me.data).data?.items ?? [];
  const hosted = useHostedEvents('UPCOMING', !!me.data).data?.items.length;

  if (me.isPending) {
    return <Loading />;
  }
  if (!me.data) {
    return (
      <Screen>
        <TopBar title="프로필" />
        <Empty title="로그인이 필요해요" action={<Button label="로그인하기" onPress={() => router.push('/login')} />}>
          로그인하면 신청한 행사와 동아리 활동을 볼 수 있어요.
        </Empty>
      </Screen>
    );
  }

  // 켤 때는 폰 권한부터 받는다 (거절하면 설정으로 안내하고 서버 값은 그대로)
  const togglePush = async (on: boolean) => {
    if (on && !(await enableOnDevice())) {
      return;
    }
    pushSetting.mutate(on);
  };

  const active = clubs?.filter((c) => c.status === 'ACTIVE') ?? [];
  const pending = clubs?.filter((c) => c.status === 'PENDING').length ?? 0;
  return (
    <Screen>
      <TopBar title="프로필" />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.md }}>
        <Pressable accessibilityRole="button" accessibilityHint="프로필 수정" onPress={() => router.push('/me/profile')} style={{ flexDirection: 'row', alignItems: 'center', gap: space.lg, paddingBottom: space.md }}>
          <Avatar uri={me.data.profilePhoto?.thumbUrl} name={me.data.nickname} size={64} />
          <View style={{ flex: 1, gap: 4 }}>
            <Text style={type.personName} numberOfLines={1}>
              {me.data.nickname}
            </Text>
            <Text style={[type.rowSub, { color: color.sub }]} numberOfLines={2}>
              {STATUS[me.data.status] ?? ((active[0] ? `${active[0].name} ${roleOf(active[0])}` : me.data.bio) || '프로필을 채워 보세요')}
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
              <InfoRow label="행사 검수" onPress={() => router.push('/admin/reviews')} />
              <InfoRow label="신고 처리" onPress={() => router.push('/admin/reports')} />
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
            {isWeb ? null : <SwitchRow label="알림 받기" value={pushSetting.isPending ? pushSetting.variables : me.data.pushEnabled} onChange={togglePush} />}
            <ErrorText>{pushSetting.isError ? messageOf(pushSetting.error) : undefined}</ErrorText>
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
