import { useState } from 'react';
import { FlatList, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useApplicants, useApprove, useReject, type Applicant } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { Button, Chip, Empty, ErrorText, Field, Sub, Text, shortDate } from '../../../../ui/kit';
import { color, type } from '../../../../ui/tokens';

const REASONS = ['모집이 끝났어요', '동아리 조건과 맞지 않아요', '본인 확인이 안 돼요'];

/** S-43 가입 신청. 실명은 이 권한자에게만 온다 */
export default function Applications() {
  const { clubId, club } = useManaged();
  const list = useApplicants(clubId);
  const approve = useApprove(clubId);
  const reject = useReject(clubId);
  const [rejecting, setRejecting] = useState<string | null>(null);
  const [reason, setReason] = useState('');
  const [error, setError] = useState<string>();

  const run = async (work: Promise<unknown>) => {
    setError(undefined);
    try {
      await work;
      setRejecting(null);
      setReason('');
    } catch (e) {
      setError(messageOf(e));
    }
  };

  const renderItem = ({ item }: { item: Applicant }) => (
    <View style={{ paddingVertical: 12, borderBottomWidth: 1, borderColor: color.line, gap: 6 }}>
      <Text style={type.bodyStrong}>
        {item.nickname} ({item.realName})
      </Text>
      <Sub>
        {shortDate(item.appliedAt)} 신청{item.previouslyKicked ? ' · 이전에 강퇴됨' : ''}
      </Sub>
      {item.bio ? <Text>{item.bio}</Text> : null}
      {rejecting === item.userId ? (
        <View style={{ gap: 8 }}>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
            {REASONS.map((r) => (
              <Chip key={r} label={r} on={reason === r} onPress={() => setReason(r)} />
            ))}
          </View>
          <Field label="거절 사유 (선택 · 동아리 기록에 남아요)" value={reason} onChangeText={setReason} maxLength={200} />
          <View style={{ flexDirection: 'row', gap: 8 }}>
            <View style={{ flex: 1 }}>
              <Button variant="plain" label="취소" onPress={() => setRejecting(null)} />
            </View>
            <View style={{ flex: 1 }}>
              <Button label="거절하기" busy={reject.isPending} onPress={() => run(reject.mutateAsync({ userId: item.userId, reason }))} />
            </View>
          </View>
        </View>
      ) : (
        <View style={{ flexDirection: 'row', gap: 8 }}>
          <View style={{ flex: 1 }}>
            <Button variant="plain" label="거절" onPress={() => { setReason(''); setRejecting(item.userId); }} />
          </View>
          <View style={{ flex: 1 }}>
            <Button label="승인" busy={approve.isPending && approve.variables === item.userId} onPress={() => run(approve.mutateAsync(item.userId))} />
          </View>
        </View>
      )}
    </View>
  );

  return (
    <ManageScreen title="가입 신청" club={club} need="MEMBER_MANAGE">
      <Sub>대기 {list.data?.items?.length ?? 0}명 · 30일이 지나면 저절로 사라져요</Sub>
      <ErrorText>{error ?? (list.error ? messageOf(list.error) : undefined)}</ErrorText>
      <FlatList
        data={list.data?.items ?? []}
        keyExtractor={(a) => a.userId}
        renderItem={renderItem}
        ListEmptyComponent={list.isPending ? <Empty>불러오는 중…</Empty> : <Empty>기다리는 신청이 없어요</Empty>}
        keyboardShouldPersistTaps="handled"
      />
    </ManageScreen>
  );
}
