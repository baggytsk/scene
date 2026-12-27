import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { FlatList } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useAppliedEvents, useScraps, type When } from '../../event/api';
import { ExploreRow, RowsLoading } from '../../event/ExploreRow';
import { DeadlineSwitch } from '../../notification/DeadlineSwitch';
import { RetryLine } from '../../ui/blocks';
import { Button, Empty, ErrorState, Header, Loading, Note, Screen, Segmented } from '../../ui/kit';

const WHENS = [
  { value: 'UPCOMING', label: '다가오는' },
  { value: 'PAST', label: '지난' },
] as const;

/** 스크랩한 행사와 클래스. 나만 본다 */
export default function MyScraps() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data && me.isError)
    return (
      <Screen>
        <Header title="스크랩한 행사" />
        <ErrorState title="회원 정보를 불러오지 못했어요" message={messageOf(me.error)} onRetry={() => void me.refetch()} />
      </Screen>
    );
  if (!me.data) return <Redirect href="/login" />;
  return <Scraps pushEnabled={me.data.pushEnabled} />;
}

function Scraps({ pushEnabled }: { pushEnabled: boolean }) {
  const [when, setWhen] = useState<When>('UPCOMING');
  const scraps = useScraps(when);
  const applied = new Set(useAppliedEvents(true).map((e) => e.eventId));
  const showSwitch = when === 'UPCOMING' && !!scraps.data?.items.length;
  return (
    <Screen>
      <Header title="스크랩한 행사" />
      <Segmented options={WHENS} value={when} onChange={setWhen} />
      {showSwitch ? <DeadlineSwitch faint={!pushEnabled} /> : null}
      {showSwitch && !pushEnabled ? (
        <Note>{isWeb ? '폰 알림은 SCENE 앱에서 받을 수 있어요. 지금은 알림 받기가 꺼져 있어 마감 알림이 오지 않아요.' : '알림 받기가 꺼져 있어 마감 알림이 오지 않아요. 알림 설정에서 켤 수 있어요.'}</Note>
      ) : null}
      {scraps.isPending ? (
        <RowsLoading />
      ) : !scraps.data ? (
        unsupported(scraps.error) ? (
          <ErrorState title="아직 지원하지 않는 서버예요" message="서버가 아직 스크랩한 행사를 지원하지 않아요." />
        ) : (
          <ErrorState message={messageOf(scraps.error)} onRetry={() => void scraps.refetch()} />
        )
      ) : (
        <FlatList
          data={scraps.data.items}
          keyExtractor={(e) => e.eventId}
          renderItem={({ item }) => <ExploreRow event={item} applied={applied.has(item.eventId)} scrapped />}
          contentContainerStyle={{ flexGrow: 1 }}
          ListEmptyComponent={
            when === 'UPCOMING' ? (
              <Empty icon="scrap" title="아직 스크랩한 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                행사 상세에서 북마크를 누르면 여기에 모여요.
              </Empty>
            ) : (
              <Empty icon="scrap" title="지난 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                지난 스크랩은 여기에 모여요.
              </Empty>
            )
          }
          ListFooterComponent={
            scraps.isError && !unsupported(scraps.error) ? (
              <RetryLine what="스크랩한 행사를" onRetry={() => void scraps.refetch()} />
            ) : scraps.data.truncated ? (
              <Note>스크랩이 많아 일부만 보여요.</Note>
            ) : undefined
          }
          refreshing={scraps.isRefetching}
          onRefresh={() => void scraps.refetch()}
        />
      )}
    </Screen>
  );
}

/** 앞 서버에는 이 주소가 없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
