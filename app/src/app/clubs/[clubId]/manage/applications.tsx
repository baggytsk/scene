import { useState } from 'react';
import { FlatList, ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useApplicants, useApprove, useMemberHistory, useReject, type Applicant } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { monthDay, seoulDate } from '../../../../reservation/seoul';
import { ListLoading } from '../../../../ui/blocks';
import { Avatar, Badge, Button, Empty, ErrorState, Header, InfoRow, Note, Row, Screen, Section, Sub, Title, notify } from '../../../../ui/kit';
import { useConfirmLeave } from '../../../../ui/leave';
import { ReasonScreen } from '../../../../ui/ReasonScreen';
import { space } from '../../../../ui/tokens';

const REASONS = ['모집 마감', '정원 초과', '정보 확인 필요'];

/** S-43 가입 신청. 실명은 이 권한자에게만 온다 */
export default function Applications() {
  const { clubId, club } = useManaged();
  const list = useApplicants(clubId);
  const [open, setOpen] = useState<Applicant | null>(null);
  if (open) return <Detail clubId={clubId} applicant={open} onBack={() => setOpen(null)} />;
  const items = list.data?.items ?? [];
  return (
    <ManageScreen title="가입 신청" club={club} need="MEMBER_MANAGE">
      {list.isPending ? (
        <ListLoading what="신청을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(a) => a.userId}
          renderItem={({ item }) => <Row title={item.nickname} sub={[`${monthDay(seoulDate(item.appliedAt))} 신청`, item.reason].filter(Boolean).join(', ')} right={<Badge label="상세 보기" />} onPress={() => setOpen(item)} />}
          ListHeaderComponent={items.length ? <Section title={`승인 대기 ${items.length}명`} /> : undefined}
          ListEmptyComponent={<Empty title="기다리는 신청이 없어요">새 신청이 오면 알림으로 알려드려요.</Empty>}
          ListFooterComponent={<Recent clubId={clubId} />}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshing={list.isRefetching}
          onRefresh={() => void list.refetch()}
        />
      )}
    </ManageScreen>
  );
}

/** S-43B 신청자 상세 → 승인 · 거절(S-43C) */
function Detail({ clubId, applicant: a, onBack }: { clubId: string; applicant: Applicant; onBack: () => void }) {
  const [rejecting, setRejecting] = useState(false);
  const approve = useApprove(clubId);
  const reject = useReject(clubId);
  useConfirmLeave(false, rejecting ? () => setRejecting(false) : onBack);
  const run = async (work: Promise<unknown>) => {
    try {
      await work;
      onBack();
    } catch (e) {
      notify('처리하지 못했어요', messageOf(e));
    }
  };
  if (rejecting) {
    return (
      <ReasonScreen
        heading="가입 거절"
        title="거절 사유를 골라주세요"
        sub="신청자에게는 거절된 것만 알리고, 사유는 동아리 기록에 남아요."
        reasons={REASONS}
        placeholder="기록에 남길 말을 적어주세요"
        maxLength={200}
        submitLabel="거절하기"
        busy={reject.isPending}
        onBack={() => setRejecting(false)}
        onSubmit={(reason) => void run(reject.mutateAsync({ userId: a.userId, reason }))}
      />
    );
  }
  return (
    <Screen
      footer={
        <>
          <Button variant="plain" label="거절하기" onPress={() => setRejecting(true)} />
          <Button label="승인하기" onPress={() => void run(approve.mutateAsync(a.userId))} busy={approve.isPending} />
        </>
      }
    >
      <Header title="가입 신청 상세" onBack={onBack} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }}>
        <View style={{ alignSelf: 'center', paddingTop: space.sm, paddingBottom: space.md }}>
          <Avatar uri={a.profilePhotoUrl} name={a.nickname} size={96} />
        </View>
        <View style={{ gap: space.sm }}>
          <Title>{a.nickname}</Title>
          <Sub>{`${monthDay(seoulDate(a.appliedAt))} 신청`}</Sub>
        </View>
        <View>
          <InfoRow label="실명" value={a.realName} />
          <InfoRow label="동아리 닉네임" value={a.nickname} />
          {a.reason ? <InfoRow label="가입 이유" value={a.reason} /> : null}
          {a.bio ? <InfoRow label="소개" value={a.bio} /> : null}
          {a.previouslyKicked ? <InfoRow label="지난 활동" value="내보낸 적이 있어요" /> : null}
        </View>
        <Note>실명은 운영진에게만 보여요.</Note>
      </ScrollView>
    </Screen>
  );
}

const MAX_RECENT = 3;

/** 최근 처리 (기록 첫 장에서) */
function Recent({ clubId }: { clubId: string }) {
  const recent = (useMemberHistory(clubId).data?.pages[0]?.items ?? []).filter((r) => r.action === 'APPROVED' || r.action === 'REJECTED').slice(0, MAX_RECENT);
  return (
    <View style={{ gap: space.md, paddingTop: space.md }}>
      {recent.length ? (
        <View>
          <Section title="최근 처리" />
          {recent.map((r) => {
            const ok = r.action === 'APPROVED';
            return <Row key={`${r.user.userId}${r.createdAt}`} title={r.user.nickname ?? '(탈퇴한 회원)'} sub={`${monthDay(seoulDate(r.createdAt))} ${ok ? '승인' : '거절'}`} right={<Badge label={ok ? '승인됨' : '거절됨'} tone={ok ? 'strong' : 'default'} />} />;
          })}
        </View>
      ) : null}
      <Note>30일이 지난 신청은 저절로 사라져요.</Note>
    </View>
  );
}
