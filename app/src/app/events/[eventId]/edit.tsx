import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ApiError, messageOf } from '../../../api/errors';
import { useEvent, useUpdateEvent, type EventDetail } from '../../../event/api';
import { useEventCreation } from '../../../event/creation';
import { isClass } from '../../../event/codes';
import { EventForm } from '../../../event/EventForm';
import { Empty, Header, Loading, Screen, goBackOr, notify } from '../../../ui/kit';

/** 행사 수정 (등록과 같은 폼). 일시 · 장소 · 신청 방식은 다시 검수, 나머지는 바로 반영 */
export default function EditEvent() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const event = useEvent(eventId);
  const creation = useEventCreation();
  if (event.isPending || creation.isPending) return <Loading />;
  if (!event.data?.manage?.manageable) {
    return (
      <Screen>
        <Header title="행사 수정" />
        <Empty title={event.error && !(event.error instanceof ApiError) ? messageOf(event.error) : '관리할 수 없는 행사예요'} />
      </Screen>
    );
  }
  const limited = creation.off && !event.data.source;
  if (limited && event.data.status !== 'PUBLISHED') {
    return (
      <Screen>
        <Header title="행사 수정" />
        <Empty title="지금은 이 행사를 고칠 수 없어요" />
      </Screen>
    );
  }
  return <Edit event={event.data} limited={limited} />;
}

/** limited: 만들기를 꺼 둔 때라 일시 · 장소 · 신청 방식만 바꿀 수 있다 (서버가 막는다) */
function Edit({ event, limited }: { event: EventDetail; limited: boolean }) {
  // 열 때의 판을 붙잡아 둔다. 뒤에서 상세가 새로 읽혀 판이 올라가면 남의 수정을 모르고 덮어쓴다
  const [opened] = useState(event);
  const [version, setVersion] = useState(event.manage!.version);
  const update = useUpdateEvent(event.eventId);
  const latest = useEvent(event.eventId);
  const review = opened.status === 'PUBLISHED';
  return (
    <EventForm
      heading={isClass(opened.kinds) ? '클래스 수정' : '행사 수정'}
      event={opened}
      submitLabel="저장"
      limited={limited}
      note={opened.source ? '저장하면 바로 바뀌고 오늘 확인한 것으로 적혀요. 다음 일괄 등록 때 시트 내용으로 돌아가니 시트도 함께 고쳐 주세요.' : limited ? '저장하면 다시 검수하고, 그동안 지금 내용이 그대로 보여요.' : review ? '일시, 장소, 신청 방식을 바꾸면 다시 검수하고, 그동안 지금 내용이 그대로 보여요. 나머지는 바로 바뀌어요.' : '저장하면 다시 검수를 받아요.'}
      onSubmit={async (body) => {
        try {
          const saved = await update.mutateAsync({ version, event: body });
          const waiting = saved.manage?.review?.status === 'REVIEW';
          notify('저장했어요', waiting ? '검수가 끝나면 알려 드릴게요.' : undefined);
          return () => goBackOr(`/events/${event.eventId}/manage`);
        } catch (e) {
          if (e instanceof ApiError && e.code === 'PHOTO_FILES_REMAIN') {
            notify('저장했어요', e.message);
            return () => goBackOr(`/events/${event.eventId}/manage`);
          }
          if (e instanceof ApiError && e.code === 'EVENT_STALE') {
            // 쓴 내용은 남기고 새 판만 받아 둔다. 한 번 더 누르면 덮어쓴다는 것을 알린다
            const fresh = await latest.refetch();
            if (fresh.data?.manage) setVersion(fresh.data.manage.version);
            throw new ApiError({ status: 409, code: e.code, detail: '그사이 다른 사람이 이 행사를 고쳤어요. 저장을 한 번 더 누르면 지금 쓴 내용으로 덮어써요.' });
          }
          throw e;
        }
      }}
    />
  );
}
