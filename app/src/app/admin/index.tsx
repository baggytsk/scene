import { router } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { AdminScreen, useIsAdmin } from '../../admin/AdminScreen';
import { usePendingCounts } from '../../admin/pendingCounts';
import { messageOf } from '../../api/errors';
import { isWeb } from '../../auth/tokens';
import { IconRow } from '../../ui/blocks';
import { Button, ErrorText, Section } from '../../ui/kit';
import { space } from '../../ui/tokens';

/** S-60 관리자 첫 화면 (서비스 관리자) */
export default function Admin() {
  const waitingQuery = usePendingCounts(useIsAdmin());
  const waiting = waitingQuery.data;
  // 0건과 못 읽은 것은 다르다
  const count = (n: number | undefined) => (n !== undefined ? `${n}건` : waitingQuery.isError ? '못 읽음' : undefined);
  return (
    <AdminScreen title="관리자">
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.md, paddingBottom: space.xxl }}>
        <View>
          <Section title="검수" />
          <IconRow icon="review" title="행사 검수" value={count(waiting?.reviews)} onPress={() => router.push('/admin/reviews')} />
          <IconRow icon="report" title="신고 처리" value={count(waiting?.reports)} onPress={() => router.push('/admin/reports')} />
          {waitingQuery.isError ? (
            <View style={{ gap: space.sm }}>
              <ErrorText>{`기다리는 건수를 불러오지 못했어요. ${messageOf(waitingQuery.error)}`}</ErrorText>
              <Button small variant="secondary" label="다시 시도" onPress={() => void waitingQuery.refetch()} busy={waitingQuery.isFetching} />
            </View>
          ) : null}
        </View>
        <View>
          <Section title="운영" />
          <IconRow icon="megaphone" title="서비스 공지 쓰기" onPress={() => router.push('/admin/notices/new')} />
          {/* 공지 목록에서 공지를 열면 더 보기에서 고치기와 내리기를 할 수 있다 */}
          <IconRow icon="list" title="서비스 공지 수정과 내리기" onPress={() => router.push('/notifications?tab=notice')} />
          <IconRow icon="landmark" title="동아리 소유자 바꾸기" onPress={() => router.push('/admin/owner-recovery')} />
          <IconRow icon="joined" title="서비스 관리자" onPress={() => router.push('/admin/admins')} />
          <IconRow icon="chart" title="서비스 지표" onPress={() => router.push('/admin/metrics')} />
        </View>
        {isWeb ? (
          <View>
            <Section title="관리 도구" />
            <IconRow icon="upload" title="행사 일괄 등록" onPress={() => router.push('/admin/import')} />
          </View>
        ) : null}
      </ScrollView>
    </AdminScreen>
  );
}
