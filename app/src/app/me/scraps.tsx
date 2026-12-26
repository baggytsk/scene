import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { FlatList } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { useAppliedEvents, useScraps, type When } from '../../event/api';
import { ExploreRow, RowsLoading } from '../../event/ExploreRow';
import { DeadlineSwitch } from '../../notification/DeadlineSwitch';
import { Button, Empty, ErrorState, Header, Loading, Note, Screen, Segmented } from '../../ui/kit';

const WHENS = [
  { value: 'UPCOMING', label: '다가오는' },
  { value: 'PAST', label: '지난' },
] as const;

/** 스크랩한 행사와 클래스. 나만 본다 */
export default function MyScraps() {
  const me = useMe();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;
  return <Scraps />;
}

function Scraps() {
  const [when, setWhen] = useState<When>('UPCOMING');
  const scraps = useScraps(when);
  const applied = new Set(useAppliedEvents(true).map((e) => e.eventId));
  return (
    <Screen>
      <Header title="스크랩한 행사" />
      <Segmented options={WHENS} value={when} onChange={setWhen} />
      {when === 'UPCOMING' ? <DeadlineSwitch /> : null}
      {scraps.isPending ? (
        <RowsLoading />
      ) : !scraps.data ? (
        <ErrorState message={messageOf(scraps.error)} onRetry={() => scraps.refetch()} />
      ) : (
        <FlatList
          data={scraps.data.items}
          keyExtractor={(e) => e.eventId}
          renderItem={({ item }) => <ExploreRow event={item} applied={applied.has(item.eventId)} scrapped />}
          contentContainerStyle={{ flexGrow: 1 }}
          ListEmptyComponent={
            when === 'UPCOMING' ? (
              <Empty title="스크랩한 행사가 없어요" action={<Button label="행사 둘러보기" onPress={() => router.navigate('/events')} />}>
                목록이나 상세에서 스크랩하면 여기에 모여요
              </Empty>
            ) : (
              <Empty title="지난 행사가 없어요" />
            )
          }
          ListFooterComponent={scraps.data.truncated ? <Note>스크랩이 많아 일부만 보여요.</Note> : undefined}
          refreshing={scraps.isRefetching}
          onRefresh={() => scraps.refetch()}
        />
      )}
    </Screen>
  );
}
