import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { FlatList, Linking, ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useEvent, useRoster, type Applicant, type Question } from '../../../event/api';
import { priceLabel } from '../../../event/codes';
import { exportRoster } from '../../../event/exportCsv';
import { ago, label } from '../../../reservation/seoul';
import { shareLink } from '../../../share/shareLink';
import { Badge, Button, Empty, ErrorState, Header, HeaderNote, InfoRow, Loading, Note, Row, Screen, SearchField, Segmented, Sub, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { useConfirmLeave } from '../../../ui/leave';
import { space } from '../../../ui/tokens';
import { Pull } from '../../../ui/Pull';

const ALL = 'ALL';
const CANCELED = 'CANCELED';

/** S-56 참가자 명단 · CSV (행사 관리자). 입금 확인 표시는 없다 */
export default function Applicants() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const roster = useRoster(eventId, !!me.data);
  const event = useEvent(eventId);
  const [tab, setTab] = useState(ALL);
  const [query, setQuery] = useState('');
  const [open, setOpen] = useState<Applicant | null>(null);
  const [busy, setBusy] = useState(false);
  const header = <Header title="참가자 명단" onBack={() => goBackOr(`/events/${eventId}/manage`)} />;

  if (me.isPending || (me.data && roster.isPending)) return <Loading />;
  if (!roster.data) {
    const denied = !me.data || (roster.error instanceof ApiError && roster.error.problem.status < 500);
    return (
      <Screen>
        {header}
        {denied ? <Empty title="관리할 수 없는 행사예요" /> : <ErrorState message={messageOf(roster.error)} onRetry={() => roster.refetch()} />}
      </Screen>
    );
  }

  const { applicants, tickets, questions, purged } = roster.data;
  const applied = applicants.filter((a) => a.status === 'APPLIED').length;
  const canceled = applicants.length - applied;
  // 종류가 많으면 칸이 좁아 이름을 못 읽는다
  const byTicket = tickets.length > 1 && tickets.length <= 3 ? tickets.map((t) => ({ value: t.ticketId, label: t.name })) : [];
  const tabs = [{ value: ALL, label: '전체' }, ...byTicket, { value: CANCELED, label: canceled ? `취소 ${canceled}` : '취소' }];
  const seats = tickets.length && tickets.every((t) => t.capacity) ? ` / ${tickets.reduce((sum, t) => sum + (t.capacity ?? 0), 0)}` : '명';
  const word = query.trim().toLowerCase();
  const shown = applicants.filter((a) => (tab === CANCELED ? a.status === 'CANCELED' : a.status === 'APPLIED' && (tab === ALL || a.ticketId === tab)) && (!word || [a.nickname, a.realName, a.depositorName].some((v) => v?.toLowerCase().includes(word))));

  const share = event.data?.status === 'PUBLISHED' && event.data.shareUrl ? { title: event.data.title, url: event.data.shareUrl } : undefined;
  if (open) return <Detail applicant={open} questions={questions} onBack={() => setOpen(null)} />;

  const download = async () => {
    if (!(await confirm('명단을 파일로 받을까요?', '실명과 연락처가 들어 있어요. 행사 운영에만 쓰고 끝나면 지워 주세요. 받은 기록이 남아요.', '받기', 'primary'))) return;
    setBusy(true);
    try {
      await exportRoster(eventId);
    } catch (e) {
      notify('파일을 받지 못했어요', messageOf(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <Screen footer={applicants.length ? <Button label="CSV 내려받기" onPress={download} busy={busy} /> : undefined}>
      <Header title="참가자 명단" onBack={() => goBackOr(`/events/${eventId}/manage`)} right={<HeaderNote>{`${applied}${seats}`}</HeaderNote>} />
      {tickets.length > 1 ? <Note>{tickets.map((t) => `${t.name} ${t.appliedCount ?? 0}${t.capacity ? ` / ${t.capacity}` : '명'}`).join(', ')}</Note> : null}
      {purged ? <Note>행사가 끝나고 30일이 지나 실명, 연락처, 답을 지웠어요</Note> : null}
      <Segmented options={tabs} value={tab} onChange={setTab} />
      <SearchField placeholder="이름 검색" value={query} onChangeText={setQuery} autoCorrect={false} />
      <FlatList
        data={shown}
        keyExtractor={(a) => a.applicationId}
        keyboardShouldPersistTaps="handled"
        renderItem={({ item: a }) => (
          <Row
            title={nameOf(a)}
            sub={[a.ticketName, a.depositorName && `입금자 ${a.depositorName}`, `${ago(a.appliedAt)} 신청`].filter(Boolean).join(', ')}
            right={a.status === 'CANCELED' && a.price > 0 ? <Badge label="환불 대상" /> : null}
            onPress={() => setOpen(a)}
          />
        )}
        ListEmptyComponent={
          word || applicants.length ? (
            <Empty title={word ? '찾는 사람이 없어요' : tab === CANCELED ? '취소한 사람이 없어요' : '아직 신청한 사람이 없어요'} />
          ) : (
            <Empty title="아직 신청자가 없어요" action={share ? <Button label="행사 공유하기" onPress={() => void shareLink(share.title, share.url)} /> : undefined}>
              행사를 공유하면 신청을 받을 수 있어요.
            </Empty>
          )
        }
        ListFooterComponent={shown.length ? <Note>실명과 연락처는 참가자를 눌렀을 때만 보여요. 행사 운영에만 써주세요.</Note> : undefined}
        refreshControl={<Pull onRefresh={() => roster.refetch()} />}
      />
    </Screen>
  );
}

/** S-56B 참가자 한 사람 */
function Detail({ applicant: a, questions, onBack }: { applicant: Applicant; questions: Question[]; onBack: () => void }) {
  useConfirmLeave(false, onBack);
  const phone = a.contact?.replace(/[^\d+]/g, '');
  const call = () => Linking.openURL(`tel:${phone}`).catch(() => notify('전화 앱을 열지 못했어요', a.contact));
  return (
    <Screen footer={phone ? <Button variant="secondary" label="연락하기" onPress={call} /> : undefined}>
      <Header title="참가자 상세" onBack={onBack} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xl }}>
        <View style={{ gap: space.sm }}>
          <Title>{a.nickname ?? '(탈퇴한 회원)'}</Title>
          <Sub>{a.status === 'CANCELED' ? (a.cancelReason === 'SELF' ? '본인이 신청을 취소했어요' : '신청자 사정으로 취소됐어요') : `${a.ticketName} 신청`}</Sub>
        </View>
        <View>
          {a.realName ? <InfoRow label="실명" value={a.realName} /> : null}
          {a.contact ? <InfoRow label="연락처" value={a.contact} /> : null}
          <InfoRow label="신청 종류" value={`${a.ticketName}, ${priceLabel(a.price)}`} />
          <InfoRow label="신청일" value={label(a.appliedAt)} />
          {a.canceledAt ? <InfoRow label="취소일" value={label(a.canceledAt)} /> : null}
          {a.affiliation ? <InfoRow label="소속" value={a.affiliation} /> : null}
          {a.depositorName ? <InfoRow label="입금자명" value={a.depositorName} /> : null}
          {questions.map((q) => (a.answers[q.questionId] ? <InfoRow key={q.questionId} label={q.label} value={a.answers[q.questionId]} /> : null))}
        </View>
        <Note>연락처는 행사 운영에만 써주세요.</Note>
      </ScrollView>
    </Screen>
  );
}

const nameOf = (a: Applicant) => a.nickname ?? '(탈퇴한 회원)';
