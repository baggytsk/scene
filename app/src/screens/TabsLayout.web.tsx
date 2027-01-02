import { Tabs } from 'expo-router';
import { Suspended } from '../auth/Suspended';
import { useMe } from '../auth/session';
import { color } from '../ui/tokens';

const TABS = [
  { name: 'home', title: '홈' },
  { name: 'events', title: '탐색' },
  { name: 'club', title: '동아리' },
  { name: 'my', title: '프로필' },
];

/** 웹의 탭 네 화면. 메뉴와 휴대폰 너비의 하단 탭은 모든 화면에 함께 있어 틀(web/Frame.web.tsx)이 그린다 */
export default function TabsLayout() {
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
      screenOptions={{ headerShown: false, sceneStyle: { backgroundColor: color.bg } }}
      tabBar={() => null}
    >
      {TABS.map((tab) => (
        <Tabs.Screen key={tab.name} name={tab.name} options={{ title: tab.title }} />
      ))}
    </Tabs>
  );
}
