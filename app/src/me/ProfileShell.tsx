import { router, usePathname, type Href } from 'expo-router';
import type { ReactNode } from 'react';
import { Platform, Pressable, View, useWindowDimensions, type ViewStyle } from 'react-native';
import { usePendingCounts } from '../admin/pendingCounts';
import { useMe } from '../auth/session';
import { contactUs } from '../contact';
import { Avatar, Icon, Text, type IconName } from '../ui/kit';
import { color, radius, space, type } from '../ui/tokens';

/** 웹 넓은 화면(왼쪽 네비와 본문이 나란히 설 때)인지. 앱에서는 늘 false라 앱 모양은 그대로다 */
export const useWebWide = () => Platform.OS === 'web' && useWindowDimensions().width >= 1100;

/** 왼쪽 네비가 보이는지. 보이면 본문에 같은 메뉴를 또 두지 않는다 */
export const useProfileNav = () => {
  const { width } = useWindowDimensions();
  const me = useMe().data;
  return Platform.OS === 'web' && width >= 768 && !!me;
};

type Item = { href: string; label: string; icon: IconName; on: (path: string) => boolean; danger?: boolean };

const ACTIVITY: Item[] = [
  { href: '/my', label: '프로필', icon: 'my', on: (p) => p === '/my' || p === '/me/profile' || p === '/me/position' || p === '/me/real-name' },
  { href: '/me/applications', label: '신청한 행사와 클래스', icon: 'events', on: (p) => p === '/me/applications' },
  { href: '/me/scraps', label: '스크랩한 행사와 클래스', icon: 'scrap', on: (p) => p === '/me/scraps' },
  { href: '/me/posts', label: '내 활동', icon: 'post', on: (p) => p === '/me/posts' },
  { href: '/me/clubs', label: '가입 신청 현황', icon: 'joined', on: (p) => p === '/me/clubs' },
];

const SETTINGS: Item[] = [
  { href: '/me/notifications', label: '알림 설정', icon: 'bell', on: (p) => p === '/me/notifications' },
  { href: '/me/blocks', label: '차단 목록', icon: 'block', on: (p) => p === '/me/blocks' },
  { href: '/me/policies', label: '약관과 정책', icon: 'shield', on: (p) => p === '/me/policies' },
];

/**
 * 프로필과 계정 화면의 웹 틀. 넓은 웹에서는 왼쪽 설정 네비를 두고 본문을 넓게 쓴다.
 * 앱과 좁은 웹에서는 자식을 그대로 그린다. 홈 바로가기는 폰에만 저장돼 웹 네비에 두지 않는다.
 */
export function ProfileShell({ children }: { children: ReactNode }) {
  const { width } = useWindowDimensions();
  const path = usePathname();
  const me = useMe().data;
  const nav = useProfileNav();
  const waiting = usePendingCounts(nav && me?.status === 'ACTIVE' && me.serviceAdmin).data;
  const pending = waiting ? waiting.reviews + waiting.reports : 0;
  if (!nav || !me) return <>{children}</>;
  const navWidth = width >= 1024 ? 240 : 200;
  return (
    <View style={{ flex: 1, width: '100%', maxWidth: 1180, alignSelf: 'center', flexDirection: 'row', alignItems: 'flex-start', paddingHorizontal: space.page }}>
      <View
        accessibilityRole="menu"
        style={
          {
            width: navWidth,
            flexShrink: 0,
            gap: space.xs,
            paddingTop: space.xl,
            paddingRight: space.lg,
            position: 'sticky',
            top: 72,
          } as ViewStyle
        }
      >
        <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md, paddingHorizontal: space.md, paddingBottom: space.lg }}>
          <Avatar uri={me.profilePhoto?.thumbUrl} name={me.nickname} size={44} />
          <Text style={[type.bodyStrong, { flex: 1 }]} numberOfLines={1}>
            {me.nickname}
          </Text>
        </View>
        {ACTIVITY.map((item) => (
          <NavRow key={item.href} item={item} active={item.on(path)} />
        ))}
        <View style={{ height: 1, backgroundColor: color.lineStrong, marginVertical: space.md }} />
        {SETTINGS.map((item) => (
          <NavRow key={item.href} item={item} active={item.on(path)} />
        ))}
        <NavRow item={{ href: '', label: '문의하기', icon: 'mail', on: () => false }} active={false} onPress={() => contactUs('SCENE 문의')} />
        {me.serviceAdmin ? <NavRow item={{ href: '/admin', label: pending ? `관리자 처리할 일 ${pending}건` : '관리자 처리할 일', icon: 'review', on: (p) => p.startsWith('/admin') }} active={path.startsWith('/admin')} /> : null}
        {me.status === 'ACTIVE' ? (
          <>
            <View style={{ height: 1, backgroundColor: color.lineStrong, marginVertical: space.md }} />
            <NavRow item={{ href: '/me/withdraw', label: '회원 탈퇴', icon: 'trash', danger: true, on: (p) => p === '/me/withdraw' }} active={path === '/me/withdraw'} />
          </>
        ) : null}
      </View>
      <View style={{ flex: 1, minWidth: 0, alignSelf: 'stretch' }}>{children}</View>
    </View>
  );
}

function NavRow({ item, active, onPress }: { item: Item; active: boolean; onPress?: () => void }) {
  const tint = item.danger ? color.danger : color.text;
  return (
    <Pressable
      accessibilityRole="menuitem"
      accessibilityState={{ selected: active }}
      onPress={onPress ?? (() => router.navigate(item.href as Href))}
      style={({ pressed }) => ({
        flexDirection: 'row',
        alignItems: 'center',
        gap: space.md,
        minHeight: 44,
        paddingHorizontal: space.md,
        borderRadius: radius.md,
        backgroundColor: active ? color.fill : pressed ? color.surface : 'transparent',
        borderWidth: 1,
        borderColor: active ? color.text : 'transparent',
      })}
    >
      <Icon name={item.icon} size={20} color={active || item.danger ? tint : color.sub} />
      <Text style={[active ? type.bodyStrong : type.menu, { color: tint, flex: 1 }]} numberOfLines={1}>
        {item.label}
      </Text>
    </Pressable>
  );
}
