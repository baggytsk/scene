import { useState } from 'react';
import { FlatList, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useApplicants, useApprove, useMemberHistory, useReject, type Applicant } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { monthDay, seoulDate } from '../../../../reservation/seoul';
import { Button, Chip, Empty, ErrorText, Field, Row, Section, Text } from '../../../../ui/kit';
import { color, space, type } from '../../../../ui/tokens';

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
    <View style={{ paddingVertical: space.sm, gap: space.sm }}>
      <View style={{ gap: 2 }}>
        <Text style={type.rowTitle}>{`${item.nickname} (${item.realName})`}</Text>
        <Text style={[type.rowSub, { color: color.sub }]}>
          {[item.bio, `${monthDay(seoulDate(item.appliedAt))} 신청`, item.previouslyKicked ? '이전에 강퇴됨' : undefined].filter(Boolean).join(', ')}
        </Text>
      </View>
      {rejecting === item.userId ? (
        <View style={{ gap: 8 }}>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
            {REASONS.map((r) => (
              <Chip key={r} label={r} on={reason === r} onPress={() => setReason(r)} />
            ))}
          </View>
          <Field label="거절 사유 (선택, 동아리 기록에 남아요)" value={reason} onChangeText={setReason} maxLength={200} />
          <View style={{ flexDirection: 'row', gap: 8 }}>
            <View style={{ flex: 1 }}>
              <Button small variant="secondary" label="취소" onPress={() => setRejecting(null)} />
            </View>
            <View style={{ flex: 1 }}>
              <Button small label="거절하기" busy={reject.isPending} onPress={() => run(reject.mutateAsync({ userId: item.userId, reason }))} />
            </View>
          </View>
        </View>
      ) : (
        <View style={{ flexDirection: 'row', gap: 8 }}>
          <View style={{ flex: 1 }}>
            <Button small variant="secondary" label="거절" onPress={() => { setReason(''); setRejecting(item.userId); }} />
          </View>
          <View style={{ flex: 1 }}>
            <Button small label="승인" busy={approve.isPending && approve.variables === item.userId} onPress={() => run(approve.mutateAsync(item.userId))} />
          </View>
        </View>
      )}
    </View>
  );

  return (
    <ManageScreen title="가입 신청" club={club} need="MEMBER_MANAGE">
      <ErrorText>{error ?? (list.error ? messageOf(list.error) : undefined)}</ErrorText>
      <FlatList
        ListHeaderComponent={<Section title={`대기 ${list.data?.items?.length ?? 0}명`} />}
        ListFooterComponent={<Approved clubId={clubId} />}
        data={list.data?.items ?? []}
        keyExtractor={(a) => a.userId}
        renderItem={renderItem}
        ListEmptyComponent={list.isPending ? <Empty>불러오는 중…</Empty> : <Empty>기다리는 신청이 없어요</Empty>}
        keyboardShouldPersistTaps="handled"
      />
    </ManageScreen>
  );
}

const MAX_RECENT = 3;

/** 최근 승인 (기록 첫 장에서) */
function Approved({ clubId }: { clubId: string }) {
  const recent = (useMemberHistory(clubId).data?.pages[0]?.items ?? []).filter((r) => r.action === 'APPROVED').slice(0, MAX_RECENT);
  return (
    <View style={{ gap: space.md }}>
      <Text style={[type.rowSub, { color: color.sub }]}>30일이 지난 신청은 저절로 사라져요.</Text>
      {recent.length ? (
        <View>
          <Section title="최근 승인" />
          {recent.map((r) => (
            <Row key={`${r.user.userId}${r.createdAt}`} title={r.user.nickname ?? '(탈퇴한 회원)'} sub={`${monthDay(seoulDate(r.createdAt))} 승인`} />
          ))}
        </View>
      ) : null}
    </View>
  );
}
