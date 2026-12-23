import { useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { FlatList, ScrollView } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { useMe } from '../../../auth/session';
import { useRoster, type Applicant } from '../../../event/api';
import { priceLabel } from '../../../event/codes';
import { exportRoster } from '../../../event/exportCsv';
import { ago, label } from '../../../reservation/seoul';
import { Badge, Button, Empty, ErrorState, Header, HeaderNote, InfoRow, Loading, Row, Screen, SearchField, Segmented, Sheet, Sub, confirm, goBackOr, notify } from '../../../ui/kit';

type Tab = 'APPLIED' | 'CANCELED';

/** S-56 참가자 명단 · CSV (행사 관리자). 입금 확인 표시는 없다 */
export default function Applicants() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const roster = useRoster(eventId, !!me.data);
  const [tab, setTab] = useState<Tab>('APPLIED');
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
        {denied ? <Empty>관리할 수 없는 행사예요</Empty> : <ErrorState message={messageOf(roster.error)} onRetry={() => roster.refetch()} />}
      </Screen>
    );
  }

  const { applicants, tickets, questions, purged } = roster.data;
  const count = (status: Tab) => applicants.filter((a) => a.status === status).length;
  const seats = tickets.length && tickets.every((t) => t.capacity) ? ` / ${tickets.reduce((sum, t) => sum + (t.capacity ?? 0), 0)}` : '명';
  const word = query.trim().toLowerCase();
  const shown = applicants.filter((a) => a.status === tab && (!word || [a.nickname, a.realName, a.depositorName].some((v) => v?.toLowerCase().includes(word))));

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
      <Header title="참가자 명단" onBack={() => goBackOr(`/events/${eventId}/manage`)} right={<HeaderNote>{`${count('APPLIED')}${seats}`}</HeaderNote>} />
      {tickets.length > 1 ? <Sub>{tickets.map((t) => `${t.name} ${t.appliedCount ?? 0}${t.capacity ? ` / ${t.capacity}` : '명'}`).join(', ')}</Sub> : null}
      {purged ? <Sub>행사가 끝나고 30일이 지나 실명, 연락처, 답을 지웠어요</Sub> : null}
      <Segmented
        options={[
          { value: 'APPLIED', label: `신청 ${count('APPLIED')}` },
          { value: 'CANCELED', label: `취소 ${count('CANCELED')}` },
        ]}
        value={tab}
        onChange={setTab}
      />
      <SearchField placeholder="이름 검색" value={query} onChangeText={setQuery} autoCorrect={false} />
      <FlatList
        data={shown}
        keyExtractor={(a) => a.applicationId}
        keyboardShouldPersistTaps="handled"
        renderItem={({ item: a }) => (
          <Row
            title={nameOf(a)}
            sub={[a.ticketName, a.depositorName && `입금자 ${a.depositorName}`, `${ago(a.appliedAt)} 신청`].filter(Boolean).join(', ')}
            right={a.status === 'CANCELED' && a.price > 0 ? <Badge label="환불 대상" tone="danger" /> : undefined}
            onPress={() => setOpen(a)}
          />
        )}
        ListEmptyComponent={<Empty>{word ? '찾는 사람이 없어요' : tab === 'APPLIED' ? '아직 신청한 사람이 없어요' : '취소한 사람이 없어요'}</Empty>}
        refreshing={roster.isRefetching}
        onRefresh={() => roster.refetch()}
      />
      {open ? (
        <Sheet title={nameOf(open)} onClose={() => setOpen(null)}>
          <ScrollView style={{ flexGrow: 0 }}>
            <InfoRow label="종류" value={`${open.ticketName}, ${priceLabel(open.price)}`} />
            <InfoRow label="신청" value={label(open.appliedAt)} />
            {open.canceledAt ? <InfoRow label={open.cancelReason === 'SELF' ? '본인 취소' : '신청자 사정으로 취소'} value={label(open.canceledAt)} /> : null}
            {open.contact ? <InfoRow label="연락처" value={open.contact} /> : null}
            {open.affiliation ? <InfoRow label="소속" value={open.affiliation} /> : null}
            {open.depositorName ? <InfoRow label="입금자명" value={open.depositorName} /> : null}
            {questions.map((q) => (open.answers[q.questionId] ? <InfoRow key={q.questionId} label={q.label} value={open.answers[q.questionId]} /> : null))}
          </ScrollView>
          <Button variant="secondary" label="닫기" onPress={() => setOpen(null)} />
        </Sheet>
      ) : null}
    </Screen>
  );
}

const nameOf = (a: Applicant) => [a.nickname ?? '(탈퇴한 회원)', a.realName].filter(Boolean).join(', ');
