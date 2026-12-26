import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { AdminScreen, useIsAdmin } from '../../../admin/AdminScreen';
import { useOwnerRecovery, useRecoverOwner } from '../../../admin/api';
import { messageOf } from '../../../api/errors';
import { monthDay } from '../../../reservation/seoul';
import { ListLoading, RadioCard } from '../../../ui/blocks';
import { Button, Empty, ErrorState, ErrorText, Field, InfoRow, MenuCard, Note, Section, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { useFormScroll } from '../../../ui/keyboard';
import { space } from '../../../ui/tokens';

const MAX_REASON = 200;
/** 활동 중은 적지 않는다 */
const STATUS: Record<string, string> = { SUSPENDED: '정지됨', WITHDRAWAL_PENDING: '탈퇴 대기' };

/** 동아리 소유자 바꾸기 2: 지금 소유자를 보고 새 소유자를 고른다 */
export default function OwnerRecovery() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const query = useOwnerRecovery(clubId, useIsAdmin());
  const recover = useRecoverOwner(clubId);
  const [to, setTo] = useState<string>();
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string>();
  const scroll = useFormScroll();
  const data = query.data;
  const target = data?.candidates.find((c) => c.userId === to);

  const submit = async () => {
    if (!data || !target) return;
    const ok = await confirm(
      '소유자를 바꿀까요?',
      `${target.nickname}님이 '${data.clubName}'의 소유자가 돼요. 이전 소유자와 운영진에게 알림이 가요.`,
      '바꾸기',
      'primary',
    );
    if (!ok) return;
    setError(undefined);
    try {
      await recover.mutateAsync({ newOwnerId: target.userId, currentOwnerId: data.owner.userId, reason });
      goBackOr('/admin/owner-recovery');
      notify('소유자를 바꿨어요', `이제 ${target.nickname}님이 '${data.clubName}'의 소유자예요.`);
    } catch (e) {
      setError(messageOf(e));
    }
  };

  return (
    <AdminScreen
      title="동아리 소유자 바꾸기"
      footer={data?.candidates.length ? <Button label="소유자 바꾸기" onPress={submit} busy={recover.isPending} disabled={!target || !reason.trim()} /> : undefined}
    >
      {query.isPending ? (
        <ListLoading what="동아리를" />
      ) : !data ? (
        <ErrorState message={messageOf(query.error)} onRetry={() => query.refetch()} />
      ) : (
        <ScrollView {...scroll.scrollProps} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
          <Title>{data.clubName}</Title>
          <MenuCard>
            <InfoRow label="동아리 이름" value="기록, 바로잡기" onPress={() => router.push(`/admin/club-name/${clubId}`)} />
            <InfoRow label="지금 소유자" value={data.owner.nickname} />
            {STATUS[data.owner.status] ? <InfoRow label="상태" value={STATUS[data.owner.status]} /> : null}
            <InfoRow label="마지막 접속" value={data.owner.lastSeen ? `${Number(data.owner.lastSeen.slice(0, 4))}년 ${monthDay(data.owner.lastSeen)}` : '접속 기록이 남아 있지 않아요'} />
          </MenuCard>
          <View>
            <Section title="새 소유자" />
            <View style={{ gap: space.sm }}>
              {data.candidates.map((c) => (
                <RadioCard key={c.userId} title={c.nickname} sub={c.roleName} on={c.userId === to} onPress={() => setTo(c.userId)} />
              ))}
              {!data.candidates.length ? (
                <Empty title="넘길 부원이 없어요">활동 중인 다른 부원이 있어야 바꿀 수 있어요.</Empty>
              ) : (
                <Note>{data.staffOnly ? '동아리를 관리할 수 있는 운영진만 나와요.' : '운영진이 없어 부원 모두가 나와요.'}</Note>
              )}
            </View>
          </View>
          {data.candidates.length ? (
            <Field label="바꾸는 이유" hint="서비스 관리 기록에만 남아요. 동아리에는 보이지 않아요." value={reason} onChangeText={setReason} maxLength={MAX_REASON} multiline onFocus={scroll.onFocus} />
          ) : null}
          <ErrorText>{error}</ErrorText>
        </ScrollView>
      )}
    </AdminScreen>
  );
}
