import { Redirect, router, useLocalSearchParams } from 'expo-router';
import { ApiError } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useMyClubs } from '../../club/api';
import { useCreateEvent } from '../../event/api';
import { EventForm } from '../../event/EventForm';
import { askAfterAction } from '../../notification/push';
import { Empty, Header, Loading, Screen, notify } from '../../ui/kit';
import { useHostableClubs } from '../../event/hostable';

/** S-24 · S-25 행사 등록. clubId가 있으면 그 동아리 명의를 미리 고른다 */
export default function NewEvent() {
  const { clubId } = useLocalSearchParams<{ clubId?: string }>();
  const me = useMe();
  const active = me.data?.status === 'ACTIVE';
  const mine = useMyClubs(active);
  const clubs = useHostableClubs(mine.data?.items ?? []);
  const create = useCreateEvent();

  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  if (!active) {
    return (
      <Screen>
        <Header title="행사 등록" />
        <Empty title="지금은 행사를 등록할 수 없는 계정이에요" />
      </Screen>
    );
  }
  if (mine.isPending || clubs.isPending) return <Loading />;

  return (
    <EventForm
      heading="행사 등록"
      clubs={clubs.items}
      hostClubId={clubs.items.find((c) => c.clubId === clubId)?.clubId}
      submitLabel={me.data.serviceAdmin ? '등록하기' : '검수 신청하기'}
      note={me.data.serviceAdmin ? '서비스 관리자가 등록하면 바로 공개돼요.' : '등록하면 검수 후 공개돼요.'}
      onSubmit={async (event, hostClubId) => {
        try {
          const created = await create.mutateAsync({ hostClubId, event });
          if (event.applyMethod === 'IN_APP') {
            // 양식이 없으면 신청을 받지 못한다. 뒤로 가면 행사 관리에 닿는다
            notify(created.status === 'PUBLISHED' ? '행사를 등록했어요' : '등록 신청했어요', '이어서 신청 양식을 만들어 주세요.');
            return () => {
              router.replace(`/events/${created.eventId}/manage`);
              router.push(`/events/${created.eventId}/form`);
            };
          }
          if (created.status === 'PUBLISHED') {
            return () => router.replace(`/events/${created.eventId}`);
          }
          notify('등록 신청했어요', '검수가 끝나면 알려 드릴게요.');
          return () => {
            router.replace(`/events/${created.eventId}/manage`);
            void askAfterAction();
          };
        } catch (e) {
          if (e instanceof ApiError) throw e;
          // 응답을 못 받았어도 서버에는 등록됐을 수 있다. 다시 누르면 두 번 등록된다
          notify('등록됐는지 확인하지 못했어요', "다시 등록하기 전에 마이 › '내가 연 행사'나 동아리 관리 › '동아리 행사'에서 확인해 주세요.");
          throw e;
        }
      }}
    />
  );
}
