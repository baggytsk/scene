import { router } from 'expo-router';
import { useState } from 'react';
import { messageOf } from '../../../../api/errors';
import { useManaged } from '../../../../club/manage';
import { useClubEvents, type When } from '../../../../event/api';
import { useEventCreation } from '../../../../event/creation';
import { ManagedList } from '../../../../event/ManagedList';
import { Empty, ErrorText, Header, Loading, Screen } from '../../../../ui/kit';

/** S-46 동아리 행사 ('동아리 정보 · 행사' 권한) */
export default function ClubEvents() {
  const { clubId, club, perms } = useManaged();
  const allowed = perms.has('CLUB_MANAGE');
  const [when, setWhen] = useState<When>('UPCOMING');
  const events = useClubEvents(clubId, when, allowed);
  const creation = useEventCreation();
  const register = creation.on ? () => router.push(`/events/new?clubId=${clubId}`) : undefined;
  if (club.isPending) return <Loading />;
  return (
    <Screen>
      <Header title="동아리 행사" />
      {club.error ? <ErrorText>{messageOf(club.error)}</ErrorText> : null}
      {club.data && !allowed ? <Empty title="이 화면을 쓸 권한이 없어요" /> : null}
      {allowed ? <ManagedList when={when} onWhen={setWhen} query={events} onRegister={register} /> : null}
    </Screen>
  );
}
