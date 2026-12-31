import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { View } from 'react-native';
import { useMe } from '../../auth/session';
import { useMyClubs } from '../../club/api';
import { useEventsOfClubs, useHostedEvents, type When } from '../../event/api';
import { useEventCreation } from '../../event/creation';
import { useHostableClubs } from '../../event/hostable';
import { ManagedList, ManagedRow } from '../../event/ManagedList';
import { Header, Loading, Screen, Section } from '../../ui/kit';
import { ProfileShell } from '../../me/ProfileShell';
import { isWeb } from '../../auth/tokens';

/** S-54 내가 연 행사. 개인 명의 다음에 내가 관리하는 동아리 명의 */
export default function HostedEvents() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Hosted />;
}

function Hosted() {
  const [when, setWhen] = useState<When>('UPCOMING');
  const events = useHostedEvents(when);
  const creation = useEventCreation();
  const mine = useMyClubs(true);
  const hostable = useHostableClubs(mine.data?.items ?? []);
  const byClub = useEventsOfClubs(hostable.items.map((c) => c.clubId), when);
  const clubEvents = hostable.items.flatMap((c, i) => (byClub[i]?.data?.items ?? []).map((event) => ({ event, host: c.name })));
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title="내가 연 행사" />
      <ManagedList
        when={when}
        onWhen={setWhen}
        query={events}
        onRegister={creation.on ? () => router.push('/events/new') : undefined}
        more={
          clubEvents.length ? (
            <View>
              <Section title="동아리 명의" />
              {clubEvents.map(({ event, host }) => (
                <ManagedRow key={event.eventId} event={event} host={host} />
              ))}
            </View>
          ) : undefined
        }
      />
    </Screen></ProfileShell>
  );
}
