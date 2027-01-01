import { Redirect, router } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useMyClubs, type MyClub } from '../../club/api';
import { contactUs } from '../../contact';
import { useLogout } from '../../me/LogoutSheet';
import { ProfileShell, useProfileNav } from '../../me/ProfileShell';
import { useNotificationSettings } from '../../notification/api';
import { useBlocks } from '../../report/api';
import { useShortcut } from '../../reservation/useShortcut';
import { Divider, LinkRow } from '../../ui/blocks';
import { ErrorState, Header, Loading, Screen, goBackOr } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** S-50A 설정. 웹의 넓은 화면은 왼쪽 네비가 같은 메뉴를 맡는다 */
export default function Settings() {
  const me = useMe();
  const nav = useProfileNav();
  const signedIn = me.data?.status === 'ACTIVE';
  const clubs = useMyClubs(signedIn).data?.items?.filter((c) => c.status === 'ACTIVE') ?? [];
  const blocks = useBlocks(signedIn).data?.items.length;
  const logout = useLogout();
  if (me.isPending) return <Loading />;
  if (!me.data && !me.isError) return <Redirect href="/login" />;
  if (me.data && nav) return <Redirect href="/my" />;
  return (
    <ProfileShell>
      <Screen wide={isWeb}>
        <Header title="설정" onBack={() => goBackOr('/my')} />
        {me.data ? (
          <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.sm, paddingBottom: space.xxl }}>
            <View>
              <NotificationRow on={me.data.pushEnabled} />
              {clubs.length && !isWeb ? <ShortcutRow clubs={clubs} /> : null}
              <LinkRow title="차단 목록" value={blocks ? `${blocks}명` : undefined} onPress={() => router.push('/me/blocks')} />
            </View>
            <Divider flat />
            <View>
              <LinkRow title="약관과 정책" onPress={() => router.push('/me/policies')} />
              <LinkRow title="문의하기" onPress={() => contactUs('SCENE 문의')} />
            </View>
            <Divider flat />
            <View>
              <LinkRow title="로그아웃" onPress={logout.ask} />
              {signedIn ? <LinkRow title="회원 탈퇴" onPress={() => router.push('/me/withdraw')} /> : null}
            </View>
          </ScrollView>
        ) : (
          <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} />
        )}
        {logout.sheet}
      </Screen>
    </ProfileShell>
  );
}

/** 알림을 다 켰는지, 일부만 켰는지. 웹에서는 폰 알림을 받지 않아 적지 않는다 */
function NotificationRow({ on }: { on: boolean }) {
  const items = useNotificationSettings().data?.items;
  const value = isWeb ? undefined : !on ? '꺼짐' : items && (items.every((i) => i.enabled) ? '켜짐' : items.some((i) => i.enabled) ? '일부 켜짐' : '꺼짐');
  return <LinkRow title="알림" value={value} onPress={() => router.push('/me/notifications')} />;
}

function ShortcutRow({ clubs }: { clubs: MyClub[] }) {
  return <LinkRow title="홈 바로가기" value={useShortcut(clubs).target?.label} onPress={() => router.push('/me/shortcut')} />;
}
