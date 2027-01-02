import { router } from 'expo-router';
import { useEffect, useState } from 'react';
import { FlatList, ScrollView, View } from 'react-native';
import { messageOf } from '../../../../api/errors';
import { useApplicants, useApprove, useKnowsNewFields, useMemberHistory, useReject, type Applicant, type MemberRecord } from '../../../../club/api';
import { ManageScreen, useManaged } from '../../../../club/manage';
import { monthDay, seoulDate } from '../../../../reservation/seoul';
import { Finished, InfoBox, ListLoading, Pair, PersonHead } from '../../../../ui/blocks';
import { Avatar, Badge, Button, ErrorState, Header, Note, Row, Screen, Section, Text, notify } from '../../../../ui/kit';
import { useConfirmLeave } from '../../../../ui/leave';
import { ReasonScreen } from '../../../../ui/ReasonScreen';
import { TableHead, TableRow, useWebOver } from '../../../../ui/table';
import { color, space, type } from '../../../../ui/tokens';
import { Pull } from '../../../../ui/Pull';

const WITHOUT = {
  OLD_APP: '질문을 받지 못한 신청이에요. 예전 버전의 앱으로 신청했거나 질문을 정하기 전에 신청했어요.',
  AUTO_JOIN: '바로 가입 동아리라 질문을 묻지 않았어요. 전에 내보낸 부원이에요.',
} as const;
const REASONS = ['모집 마감', '정원 초과', '신청 내용을 더 자세히 적어 주세요'];

/** 신청이 끝난 모양 */
const OUTCOMES: Partial<Record<MemberRecord['action'], string>> = { APPROVED: '승인', AUTO_JOINED: '바로 가입', REJECTED: '거절', CANCELED: '신청 취소', EXPIRED: '기간 지남' };

/** S-43 가입 신청. 실명은 이 권한자에게만 온다 */
export default function Applications() {
  const table = useWebOver();
  /** 표 옆에 신청 상세를 나란히 */
  const split = useWebOver(1199);
  const { clubId, club, perms } = useManaged();
  const allowed = perms.has('MEMBER_MANAGE');
  const list = useApplicants(clubId, allowed);
  const [open, setOpen] = useState<Applicant | null>(null);
  const items = list.data?.items ?? [];
  const now = open && items.find((a) => a.userId === open.userId);
  const detail = open && allowed ? <Detail key={open.userId} clubId={clubId} applicant={now ?? open} gone={!now} onBack={() => setOpen(null)} /> : null;
  if (detail && !split) return detail;
  const columns = [{ label: '신청자', flex: 1.2 }, ...(detail ? [] : [{ label: '가입 이유' }]), { label: '신청일', width: 96 }, { label: '상태', width: 110 }, { label: '상세', width: 64 }];
  const main = (
    <ManageScreen title="가입 신청" club={club} need="MEMBER_MANAGE">
      {list.isPending ? (
        <ListLoading what="신청을" />
      ) : !list.data ? (
        <ErrorState message={messageOf(list.error)} onRetry={() => void list.refetch()} />
      ) : (
        <FlatList
          data={items}
          keyExtractor={(a) => a.userId}
          renderItem={({ item }) =>
            table ? (
              <TableRow
                columns={columns}
                name={`${item.nickname}, 승인 대기 중`}
                onPress={() => { setOpen(item); void list.refetch(); }}
                cells={[
                  <View style={{ flexDirection: 'row', alignItems: 'center', gap: space.md }}>
                    <Avatar uri={item.profilePhotoUrl} name={item.nickname} size={40} />
                    <View style={{ flex: 1, minWidth: 0 }}>
                      <Text style={type.bodyStrong} numberOfLines={1}>{item.nickname}</Text>
                      <Text style={[type.tinySub, { color: color.sub }]} numberOfLines={1}>아직 부원이 아니에요</Text>
                    </View>
                  </View>,
                  ...(detail ? [] : [item.reason ?? '']),
                  monthDay(seoulDate(item.appliedAt)),
                  <Badge label="승인 대기 중" tone="soon" />,
                  <Text style={[type.captionStrong, { color: color.subStrong }]}>상세 보기</Text>,
                ]}
              />
            ) : (
              <Row plain subLines={2} left={<Avatar uri={item.profilePhotoUrl} name={item.nickname} size={44} />} title={item.nickname} sub={[`${monthDay(seoulDate(item.appliedAt))} 신청`, item.reason].filter(Boolean).join(', ')} onPress={() => { setOpen(item); void list.refetch(); }} />
            )
          }
          ListHeaderComponent={
            items.length ? (
              <View>
                <Section title={`승인 대기 ${items.length}명`} />
                {table ? <TableHead columns={columns} /> : null}
              </View>
            ) : undefined
          }
          ListEmptyComponent={<Finished icon="club" title="새 가입 신청이 없어요" action={<Button variant="secondary" label="동아리 관리로 돌아가기" onPress={() => router.dismissTo(`/clubs/${clubId}/manage`)} />} />}
          ListFooterComponent={<Recent clubId={clubId} />}
          contentContainerStyle={{ paddingBottom: space.xxl }}
          refreshControl={<Pull onRefresh={() => list.refetch()} />}
        />
      )}
    </ManageScreen>
  );
  if (!split) return main;
  return (
    <View style={{ flex: 1, flexDirection: 'row' }}>
      <View style={{ flex: 1, minWidth: 0 }}>{main}</View>
      {detail ? <View style={{ width: 380, borderLeftWidth: 1, borderLeftColor: color.line }}>{detail}</View> : null}
    </View>
  );
}

/** S-43B 신청자 상세 → 승인 · 거절(S-43C) */
function Detail({ clubId, applicant: a, gone, onBack }: { clubId: string; applicant: Applicant; /** 그사이 취소됐거나 다른 운영진이 처리했다 */ gone: boolean; onBack: () => void }) {
  const [rejecting, setRejecting] = useState(false);
  const approve = useApprove(clubId);
  const reject = useReject(clubId);
  useConfirmLeave(false, rejecting ? () => setRejecting(false) : onBack);
  const knowsNew = useKnowsNewFields(clubId);
  const last = useMemberHistory(clubId, true, a.userId).data?.pages[0]?.items?.find((r) => OUTCOMES[r.action]);
  /** 보내는 중이거나 끝났다. 반대쪽 버튼을 잠그고, 목록에서 사라져도 화면을 바꾸지 않는다 */
  const [sent, setSent] = useState(false);
  const run = async (work: () => Promise<unknown>) => {
    if (sent) return;
    setSent(true);
    try {
      await work();
      onBack();
    } catch (e) {
      setSent(false);
      notify('처리하지 못했어요', messageOf(e));
    }
  };
  if (gone && !sent) {
    return (
      <Screen>
        <Header title="가입 신청 상세" onBack={onBack} />
        <Finished icon="check" title="이미 끝난 신청이에요" action={<Button variant="secondary" label="신청 목록으로" onPress={onBack} />}>신청자가 취소했거나 다른 운영진이 처리했어요.</Finished>
      </Screen>
    );
  }
  if (rejecting) {
    return (
      <ReasonScreen
        heading="가입 거절"
        title="가입 거절 사유"
        sub="사유 없이 거절해도 돼요."
        reasons={REASONS}
        placeholder={knowsNew ? '신청자에게 남길 말을 적어주세요' : '거절한 까닭을 적어주세요'}
        hint={knowsNew ? '신청자에게 전달돼요' : '동아리 기록에만 남아요'}
        optional
        maxLength={200}
        submitLabel="거절하기"
        busy={sent}
        onBack={() => setRejecting(false)}
        onSubmit={(reason) => void run(() => reject.mutateAsync({ userId: a.userId, reason }))}
      />
    );
  }
  const facts = [
    { label: '실명', value: a.realName },
    { label: '동아리 닉네임', value: a.nickname },
    { label: '가입 이유', value: a.reason },
    { label: '소개', value: a.bio },
    { label: '지난 신청', value: last && `${monthDay(seoulDate(last.createdAt))} ${OUTCOMES[last.action]}` },
    { label: '지난 활동', value: a.previouslyKicked && '내보낸 적이 있어요' },
  ].flatMap(({ label, value }) => (value ? [{ label, value }] : []));
  // 앞 서버는 답을 주지 않는다
  const answers = a.answers ?? [];
  return (
    <Screen
      narrow
      footer={
        <Pair
          left={<Button variant="secondary" label="거절하기" onPress={() => setRejecting(true)} disabled={sent} />}
          right={<Button label="승인하기" onPress={() => void run(() => approve.mutateAsync(a.userId))} busy={sent} />}
        />
      }
    >
      <Header title="가입 신청 상세" onBack={onBack} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }}>
        <PersonHead uri={a.profilePhotoUrl} name={a.nickname} sub={`${monthDay(seoulDate(a.appliedAt))} 신청`} />
        <InfoBox items={facts} />
        {answers.length || a.withoutAnswers ? (
          <View style={{ gap: space.md }}>
            <Section title="질문 답변" />
            {answers.map((x, i) => (
              <View key={i} style={{ gap: space.xs }}>
                <Text style={type.bodyStrong}>{x.label}</Text>
                <Text selectable style={type.prose}>{x.answer}</Text>
              </View>
            ))}
            {a.withoutAnswers ? <Note>{WITHOUT[a.withoutAnswers]}</Note> : null}
          </View>
        ) : null}
        <Note>{answers.length ? '운영진과 부원 관리 권한자에게만 보여요. 답은 승인하거나 거절하면 지워져요.' : '운영진과 부원 관리 권한자에게만 보여요.'}</Note>
      </ScrollView>
    </Screen>
  );
}

const MAX_RECENT = 3;
/** 다른 기록만 이어지면 여기까지만 더 읽는다 */
const MAX_PAGES = 5;

/** 최근 처리. 기록에서 승인 · 거절만 고르고, 모자라면 다음 장을 읽는다 */
function Recent({ clubId }: { clubId: string }) {
  const { data, hasNextPage, isFetching, isFetchNextPageError, fetchNextPage } = useMemberHistory(clubId, true);
  const pages = data?.pages ?? [];
  const recent = pages.flatMap((p) => p.items ?? []).filter((r) => r.action === 'APPROVED' || r.action === 'REJECTED').slice(0, MAX_RECENT);
  const more = hasNextPage && !isFetching && !isFetchNextPageError && recent.length < MAX_RECENT && pages.length < MAX_PAGES;
  useEffect(() => {
    if (more) void fetchNextPage();
  }, [more, fetchNextPage]);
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
