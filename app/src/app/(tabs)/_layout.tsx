import { Tabs } from 'expo-router';
import { colors } from '../../ui/kit';

/** 하단 탭 4개 (홈 · 행사 · 내 동아리 · 마이). 아이콘은 디자인 방향이 나오면 */
export default function TabsLayout() {
  return (
    <Tabs
      screenOptions={{
        headerShown: false,
        tabBarActiveTintColor: colors.text,
        tabBarInactiveTintColor: colors.sub,
        tabBarIconStyle: { display: 'none' },
        tabBarLabelStyle: { fontSize: 14, fontWeight: '600' },
      }}
    >
      <Tabs.Screen name="home" options={{ title: '홈' }} />
      <Tabs.Screen name="events" options={{ title: '행사' }} />
      <Tabs.Screen name="club" options={{ title: '내 동아리' }} />
      <Tabs.Screen name="my" options={{ title: '마이' }} />
    </Tabs>
  );
}
