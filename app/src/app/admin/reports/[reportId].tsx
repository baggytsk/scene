import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { PhotoPager } from '../../../PhotoPager';
import { messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useHandleReport, useLiftSuspension, useReportDetail, type ReportDetail } from '../../../report/api';
import { LENGTHS, REASONS, TARGETS, suspendedUntil, type SuspensionLength } from '../../../report/labels';
import { label } from '../../../reservation/seoul';
import { Button, Card, CardSub, Check, ChipGroup, Empty, ErrorState, ErrorText, Header, InfoRow, Loading, Note, Screen, Section, Sub, Text, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { space, type } from '../../../ui/tokens';

const STATES = { SAME: '신고 당시 그대로', CHANGED: '신고 뒤에 고쳐짐', REMOVED: '지워짐' } as const;
const ACCOUNTS = { ACTIVE: '이용 중', SUSPENDED: '이용 정지 중', WITHDRAWAL_PENDING: '탈퇴 대기 중', WITHDRAWN: '탈퇴함' } as const;
const REMOVES = {
  POST: '글을 지워요',
  POST_COMMENT: '댓글을 지워요',
  EVENT: '행사를 지우고 신청자에게 취소를 알려요',
  EVENT_COMMENT: '댓글을 지워요',
  CLUB: '동아리 소개와 대표 사진을 비워요',
  USER: '닉네임을 임시 닉네임으로 바꾸고 소개와 사진을 비워요',
} as const;

/** S-64 신고 상세 (서비스 관리자). 신고한 사람은 보이지 않는다 */
export default function ReportScreen() {
  const { reportId } = useLocalSearchParams<{ reportId: string }>();
  const me = useMe();
  const admin = !!me.data?.serviceAdmin;
  const report = useReportDetail(reportId, admin);
  const back = () => goBackOr('/admin/reports');

  if (me.isPending || (admin && report.isPending)) return <Loading />;
  if (!admin || !report.data) {
    return (
      <Screen>
        <Header title="신고 상세" onBack={back} />
        {admin ? <ErrorState message={messageOf(report.error)} onRetry={() => void report.refetch()} /> : <Empty title="볼 수 없는 화면이에요" />}
      </Screen>
    );
  }
  return <Detail key={report.data.status} report={report.data} onBack={back} />;
}

function Detail({ report: r, onBack }: { report: ReportDetail; onBack: () => void }) {
  const handle = useHandleReport(r.reportId);
  const lift = useLiftSuspension();
  const [remove, setRemove] = useState(false);
  const [length, setLength] = useState<SuspensionLength>();
  const [error, setError] = useState<string>();
  const { author } = r;
  const canRemove = r.contentState !== 'REMOVED';
  const canSuspend = !author.serviceAdmin && author.status !== 'WITHDRAWN';

  const submit = async (dismiss: boolean) => {
    const plan = [remove && REMOVES[r.targetType], length && `${LENGTHS[length]} 이용 정지해요`].filter(Boolean).join('. ');
    const asked = dismiss
      ? await confirm('신고를 반려할까요?', '아무것도 바꾸지 않고 닫아요.', '반려하기', 'primary')
      : await confirm('이대로 처리할까요?', `${plan}. 지운 내용은 되돌릴 수 없어요.`, '처리하기', remove ? 'danger' : 'primary');
    if (!asked) return;
    setError(undefined);
    try {
      await handle.mutateAsync(dismiss ? 'DISMISS' : { removeContent: remove, suspension: length });
      onBack();
    } catch (e) {
      setError(messageOf(e));
    }
  };
  const doLift = async (suspensionId: string) => {
    if (!(await confirm('이용 정지를 풀까요?', '바로 다시 이용할 수 있어요. 취소된 행사 신청은 돌아오지 않아요.', '정지 풀기', 'primary'))) return;
    lift.mutate(suspensionId, { onError: (e) => notify('정지를 풀지 못했어요', messageOf(e)) });
  };

  const open = r.status === 'OPEN';
  return (
    <Screen
      footer={
        open ? (
          <>
            <ErrorText>{error}</ErrorText>
            <Button label="처리하기" onPress={() => void submit(false)} disabled={!remove && !length} busy={handle.isPending} />
            <Button variant="plain" label="반려하기" onPress={() => void submit(true)} disabled={handle.isPending} />
          </>
        ) : undefined
      }
    >
      <Header title="신고 상세" onBack={onBack} />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          <Title>{`${TARGETS[r.targetType]} 신고`}</Title>
          <Sub>{[r.clubName, STATES[r.contentState]].filter(Boolean).join(', ')}</Sub>
        </View>
        {r.handling ? (
          <Card>
            <Text style={type.bodyStrong}>{r.status === 'DISMISSED' ? '반려했어요' : r.handling.contentRemoved ? '내용을 지웠어요' : '이용을 정지했어요'}</Text>
            <CardSub>{`${r.handling.handler ?? '(탈퇴한 회원)'}, ${label(r.handling.handledAt)}`}</CardSub>
          </Card>
        ) : null}
        <View style={{ gap: space.md }}>
          <Section title={`신고 ${r.entries.length}건`} />
          {r.entries.map((e, i) => (
            <Card key={i}>
              <Text style={type.bodyStrong}>{REASONS[e.reason]}</Text>
              <CardSub>{[label(e.createdAt), e.detail].filter(Boolean).join('\n')}</CardSub>
              <View style={{ paddingTop: space.md, gap: space.sm }}>
                <Note>신고 당시 내용</Note>
                <Text selectable style={type.prose}>
                  {e.text || '(글 없음)'}
                </Text>
                <PhotoPager photos={e.photos.map((url) => ({ photoId: url, url }))} label="신고 당시 사진" />
              </View>
            </Card>
          ))}
        </View>
        <View>
          <Section title={r.targetType === 'CLUB' ? '소유자' : '작성자'} />
          <InfoRow label="닉네임" value={author.nickname ?? '(탈퇴한 회원)'} />
          <InfoRow label="계정" value={author.serviceAdmin ? '서비스 관리자' : ACCOUNTS[author.status]} />
          <InfoRow label="최근 90일 처리된 신고" value={`${author.recentHandled}건`} />
          {r.targetClubId ? <InfoRow label="동아리 이름" value="기록, 바로잡기" onPress={() => router.push(`/admin/club-name/${r.targetClubId}`)} /> : null}
          {author.suspensions.map((s) => (
            <View key={s.suspensionId}>
              <InfoRow label={`정지, ${REASONS[s.reason]}`} value={s.liftedAt ? `${label(s.liftedAt)}에 풀림` : suspendedUntil(s.endsAt)} />
              {s.fromThisReport && !s.liftedAt ? <Button variant="secondary" label="정지 풀기" onPress={() => void doLift(s.suspensionId)} busy={lift.isPending} /> : null}
            </View>
          ))}
        </View>
        {open ? (
          <View style={{ gap: space.md }}>
            <Section title="처리 방법" />
            {canRemove ? <Check label="내용 지우기" sub={REMOVES[r.targetType]} checked={remove} onToggle={() => setRemove((v) => !v)} /> : <Note>이미 지워져서 지울 내용이 없어요.</Note>}
            {canSuspend ? (
              <View style={{ gap: space.sm }}>
                <Text style={type.bodyStrong}>이용 정지</Text>
                <ChipGroup
                  options={(Object.keys(LENGTHS) as SuspensionLength[]).map((value) => ({ value, label: LENGTHS[value] }))}
                  selected={length ? [length] : []}
                  onPick={(value) => setLength((now) => (now === value ? undefined : value))}
                />
                <Note>{length === 'PERMANENT' ? '모든 기기에서 로그아웃되고, 행사 신청과 직접 연 개인 행사가 취소돼요.' : '모든 기기에서 로그아웃되고, 시작 전 행사 신청이 취소돼요.'}</Note>
              </View>
            ) : (
              <Note>{author.serviceAdmin ? '서비스 관리자는 정지할 수 없어요.' : '탈퇴한 회원이라 정지할 수 없어요.'}</Note>
            )}
          </View>
        ) : null}
      </ScrollView>
    </Screen>
  );
}
