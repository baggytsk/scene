import { Tabs } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Suspended } from '../auth/Suspended';
import { useMe } from '../auth/session';
import { Icon, type IconName } from '../ui/kit';
import { color, size, space, type } from '../ui/tokens';

const TABS: { name: string; title: string; icon: IconName }[] = [
  { name: 'home', title: '홈', icon: 'home' },
  { name: 'events', title: '탐색', icon: 'explore' },
  { name: 'club', title: '동아리', icon: 'clubTab' },
  { name: 'my', title: '프로필', icon: 'my' },
];

/** 하단 탭 4개. 선 아이콘 + 글, 켜진 탭은 잉크 · 꺼진 탭은 보조색 */
export default function TabsLayout() {
  const insets = useSafeAreaInsets();
  const me = useMe();
  if (me.data?.status === 'WITHDRAWAL_PENDING') {
    // 루트의 탈퇴 대기 화면이 덮는다. 뒤에서 막힌 조회를 하지 않게 그리지 않는다
    return null;
  }
  if (me.data?.status === 'SUSPENDED') {
    return <Suspended suspension={me.data.suspension} />;
  }
  return (
    <Tabs
      backBehavior="initialRoute"
      screenOptions={{
        headerShown: false,
        tabBarActiveTintColor: color.text,
        tabBarInactiveTintColor: color.sub,
        tabBarLabelStyle: { ...type.tab, marginTop: space.xs },
        // 높이를 정하면 아래 안전 영역도 직접 더해야 한다 (기본 49는 글이 잘림)
        tabBarStyle: { height: Math.max(size.tabBar, 54 + insets.bottom), paddingTop: space.sm, backgroundColor: color.bg, borderTopColor: color.lineStrong, borderTopWidth: 1 },
      }}
    >
      {TABS.map((tab) => (
        <Tabs.Screen
          key={tab.name}
          name={tab.name}
          options={{
            title: tab.title,
            tabBarIcon: ({ focused }) => <Icon name={tab.icon} size={size.iconSm} color={focused ? color.text : color.sub} />,
          }}
        />
      ))}
    </Tabs>
  );
}
