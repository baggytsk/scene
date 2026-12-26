import { Tabs } from 'expo-router';
import { Suspended } from '../auth/Suspended';
import { useMe } from '../auth/session';
import type { IconName } from '../ui/kit';
import { Go } from '../web/Go';
import { Icon } from '../web/Icon';

const TABS: { name: string; title: string; icon: IconName }[] = [
  { name: 'home', title: '홈', icon: 'home' },
  { name: 'events', title: '탐색', icon: 'explore' },
  { name: 'club', title: '동아리', icon: 'landmark' },
  { name: 'my', title: '프로필', icon: 'my' },
];

/** 웹의 탭 네 화면. 아래 탭은 휴대폰 너비(680 이하)에서만 보이고, 그보다 넓으면 헤더 메뉴를 쓴다 */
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
      screenOptions={{ headerShown: false }}
      tabBar={({ state }) => (
        <nav className="sw tabbar" aria-label="아래 메뉴">
          {TABS.map((tab) => (
            <Go key={tab.name} href={`/${tab.name}`} how="navigate" aria-current={state.routes[state.index]?.name === tab.name ? 'page' : undefined}>
              <Icon name={tab.icon} size={22} />
              {tab.title}
            </Go>
          ))}
        </nav>
      )}
    >
      {TABS.map((tab) => (
        <Tabs.Screen key={tab.name} name={tab.name} options={{ title: tab.title }} />
      ))}
    </Tabs>
  );
}
