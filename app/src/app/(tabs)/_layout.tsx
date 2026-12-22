import { Tabs } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { Icon, type IconName } from '../../ui/kit';
import { color, space, type } from '../../ui/tokens';

const TABS: { name: string; title: string; icon: IconName }[] = [
  { name: 'home', title: '홈', icon: 'home' },
  { name: 'events', title: '행사', icon: 'events' },
  { name: 'club', title: '내 동아리', icon: 'club' },
  { name: 'my', title: '마이', icon: 'my' },
];

/** 하단 탭 4개. 선 아이콘 + 글, 켜진 탭은 잉크 · 꺼진 탭은 아이콘 faint · 글 sub (글 대비 4.5) */
export default function TabsLayout() {
  const insets = useSafeAreaInsets();
  return (
    <Tabs
      screenOptions={{
        headerShown: false,
        tabBarActiveTintColor: color.text,
        tabBarInactiveTintColor: color.sub,
        tabBarLabelStyle: { ...type.tab, marginTop: space.xs },
        // 높이를 정하면 아래 안전 영역도 직접 더해야 한다 (기본 49는 글이 잘림)
        tabBarStyle: { height: 64 + insets.bottom, paddingTop: space.sm, backgroundColor: color.bg, borderTopColor: color.line, borderTopWidth: 1 },
      }}
    >
      {TABS.map((tab) => (
        <Tabs.Screen
          key={tab.name}
          name={tab.name}
          options={{
            title: tab.title,
            tabBarIcon: ({ focused }) => <Icon name={tab.icon} color={focused ? color.text : color.faint} />,
          }}
        />
      ))}
    </Tabs>
  );
}
