import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { useMe } from '../../auth/session';
import { useHostedEvents, type When } from '../../event/api';
import { ManagedList } from '../../event/ManagedList';
import { Header, HeaderAction, Loading, Screen, Sub } from '../../ui/kit';

/** S-54 내가 연 행사 (개인 명의). 동아리 명의는 동아리 관리의 '동아리 행사' */
export default function HostedEvents() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Hosted />;
}

function Hosted() {
  const [when, setWhen] = useState<When>('UPCOMING');
  const events = useHostedEvents(when);
  const register = () => router.push('/events/new');
  return (
    <Screen>
      <Header title="내가 연 행사" right={<HeaderAction label="+ 등록" onPress={register} />} />
      <ManagedList when={when} onWhen={setWhen} query={events} onRegister={register} />
      <Sub>동아리 이름으로 연 행사는 동아리 관리에 있어요</Sub>
    </Screen>
  );
}
