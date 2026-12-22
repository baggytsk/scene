import { router } from 'expo-router';
import { useState } from 'react';
import { messageOf } from '../../../../api/errors';
import { useManaged } from '../../../../club/manage';
import { useClubEvents, type When } from '../../../../event/api';
import { ManagedList } from '../../../../event/ManagedList';
import { Empty, ErrorText, Header, HeaderAction, Loading, Screen } from '../../../../ui/kit';

/** S-46 동아리 행사 ('동아리 정보 · 행사' 권한) */
export default function ClubEvents() {
  const { clubId, club, perms } = useManaged();
  const allowed = perms.has('CLUB_MANAGE');
  const [when, setWhen] = useState<When>('UPCOMING');
  const events = useClubEvents(clubId, when, allowed);
  const register = () => router.push(`/events/new?clubId=${clubId}`);
  if (club.isPending) return <Loading />;
  return (
    <Screen>
      <Header title="동아리 행사" right={allowed ? <HeaderAction label="+ 등록" onPress={register} /> : undefined} />
      {club.error ? <ErrorText>{messageOf(club.error)}</ErrorText> : null}
      {club.data && !allowed ? <Empty>이 화면을 쓸 권한이 없어요</Empty> : null}
      {allowed ? <ManagedList when={when} onWhen={setWhen} query={events} onRegister={register} /> : null}
    </Screen>
  );
}
