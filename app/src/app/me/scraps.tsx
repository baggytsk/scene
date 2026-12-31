import { Redirect, router } from 'expo-router';
import { useState } from 'react';
import { FlatList, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useAppliedEvents, useScraps, type When } from '../../event/api';
import { ExploreRow, RowsLoading } from '../../event/ExploreRow';
import { DeadlineSwitch } from '../../notification/DeadlineSwitch';
import { RetryLine } from '../../ui/blocks';
import { Button, Empty, ErrorState, Header, Loading, Note, Screen, Segmented } from '../../ui/kit';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';
import { EventPanel } from '../../me/EventPanel';
import { space } from '../../ui/tokens';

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
      <ProfileShell><Screen wide={isWeb}>
        <Header title={isWeb ? '스크랩한 행사와 클래스' : '스크랩한 행사'} />
        <ErrorState title="회원 정보를 불러오지 못했어요" message={messageOf(me.error)} onRetry={() => void me.refetch()} />
      </Screen></ProfileShell>
    );
  if (!me.data) return <Redirect href="/login" />;
  return <Scraps pushEnabled={me.data.pushEnabled} />;
}

function Scraps({ pushEnabled }: { pushEnabled: boolean }) {
  const [when, setWhen] = useState<When>('UPCOMING');
  const [pickedId, setPickedId] = useState<string>();
  const wide = useWebWide();
  const scraps = useScraps(when);
  const applied = new Set(useAppliedEvents(true).map((e) => e.eventId));
  const showSwitch = when === 'UPCOMING' && !!scraps.data?.items.length;
  const picked = scraps.data?.items.find((e) => e.eventId === pickedId) ?? scraps.data?.items[0];
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title={isWeb ? '스크랩한 행사와 클래스' : '스크랩한 행사'} />
      <View style={wide ? { maxWidth: 360 } : undefined}>
        <Segmented options={WHENS} value={when} onChange={setWhen} />
      </View>
      {wide && scraps.data ? <Note>{`${when === 'UPCOMING' ? '다가오는' : '지난'} 스크랩 ${scraps.data.items.length}건${scraps.data.truncated ? ' 이상' : ''}`}</Note> : null}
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
        <View style={wide ? { flex: 1, flexDirection: 'row', alignItems: 'flex-start', gap: space.xl } : { flex: 1 }}>
        <FlatList
          style={wide ? { flex: 1 } : undefined}
          data={scraps.data.items}
          keyExtractor={(e) => e.eventId}
          renderItem={({ item }) => <ExploreRow event={item} applied={applied.has(item.eventId)} scrapped onPress={wide ? () => setPickedId(item.eventId) : undefined} />}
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
        {wide ? (
          <EventPanel
            event={picked}
            status={picked && applied.has(picked.eventId) ? '신청했어요' : undefined}
            note={picked ? '스크랩을 끄려면 행사 상세에서 북마크를 눌러 주세요.' : undefined}
          />
        ) : null}
        </View>
      )}
    </Screen></ProfileShell>
  );
}

/** 앞 서버에는 이 주소가 없다 */
const unsupported = (error: unknown) => error instanceof ApiError && error.problem.status === 404;
