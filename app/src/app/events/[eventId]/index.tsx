import * as Clipboard from 'expo-clipboard';
import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { Image, Pressable, ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { contactUs } from '../../../contact';
import { useMe } from '../../../auth/session';
import { GENRES } from '../../../club/codes';
import { useCancelApplication, useEvent, useEventComments, useLikeEvent, type EventDetail } from '../../../event/api';
import { EVENT_KINDS, isInstagram, manageStatus, openLink, priceLabel, seatsLabel } from '../../../event/codes';
import { PhotoViewer } from '../../../PhotoPager';
import { AccountCheck, ApproveBar, ChangeCard, RejectReview } from '../../../event/ReviewBar';
import { dDay, deviceIsNotSeoul, eventLabel, monthDay, seoulDate } from '../../../reservation/seoul';
import { whenLabel } from '../../../event/when';
import { ReportSheet } from '../../../report/ReportMenu';
import { shareLink } from '../../../share/shareLink';
import { Hero, InfoCards, RoundAction, type Info } from '../../../ui/blocks';
import { Button, Card, CardSub, Empty, ErrorState, Header, IconButton, Loading, Note, Row, Screen, Text, confirm, goBackOr, notify } from '../../../ui/kit';
import { color, radius, space, type } from '../../../ui/tokens';

/** S-23 행사 상세. 공유 링크(/e/…) · 알림이 여기로 온다. 비로그인도 본다 */
export default function EventScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  const like = useLikeEvent(eventId);
  const [viewing, setViewing] = useState(false);
  const [rejecting, setRejecting] = useState(false);
  const [reporting, setReporting] = useState(false);
  const toComments = () => router.push(`/events/${eventId}/comments`);

  if (event.isPending) return <Loading />;
  if (!event.data) {
    // 검수 중 · 반려 · 지움을 구분해 알리지 않는다
    const gone = event.error instanceof ApiError && [400, 404].includes(event.error.problem.status);
    return (
      <Screen>
        <Header title="행사 상세" onBack={() => goBackOr('/events')} />
        {gone ? (
          <Empty title="볼 수 없는 행사예요" action={<Button variant="secondary" label="행사 둘러보기" onPress={() => router.replace('/events')} />}>
            지워졌거나 아직 공개되지 않은 행사예요.
          </Empty>
        ) : (
          <ErrorState message={messageOf(event.error)} onRetry={() => event.refetch()} />
        )}
      </Screen>
    );
  }

  const e = event.data;
  const review = e.manage?.review;
  const reviewing = !!me.data?.serviceAdmin && review?.status === 'REVIEW';
  const copyAddress = async () => {
    await Clipboard.setStringAsync(e.address);
    notify('주소를 복사했어요', e.address);
  };
  const toggleLike = () => {
    if (!me.data) {
      loginThenReturn(`/events/${eventId}`);
      return;
    }
    like.mutate(!e.likedByMe, { onError: (error) => notify('다시 해 주세요', messageOf(error)) });
  };
  // 공개 전에는 받은 사람이 열 수 없다
  const share = e.status === 'PUBLISHED' ? e.shareUrl : undefined;
  const isPublic = e.status === 'PUBLISHED' || e.status === 'CANCELED';
  const done = () => goBackOr('/admin/reviews');
  if (rejecting && reviewing && review) {
    return <RejectReview event={e} review={review} onDone={done} onBack={() => setRejecting(false)} />;
  }

  return (
    <Screen footer={reviewing && review ? <ApproveBar event={e} review={review} onDone={done} onReject={() => setRejecting(true)} /> : <ApplyBar event={e} loggedIn={!!me.data} />}>
      <Header
        title={reviewing ? '검수' : '행사 상세'}
        onBack={() => goBackOr('/events')}
        right={
          <View style={{ flexDirection: 'row' }}>
            {share ? <IconButton icon="share" name="공유" onPress={() => void shareLink(e.title, share)} /> : null}
            {isPublic && !reviewing && !e.manage ? <IconButton icon="more" name="더 보기" onPress={() => (me.data ? setReporting(true) : loginThenReturn(`/events/${eventId}`))} /> : null}
          </View>
        }
      />
      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ gap: 14, paddingBottom: space.xxl }}>
        {!reviewing && e.manage && !isPublic ? (
          <Notice title={manageStatus(e.status, review)} sub={review?.status === 'REJECTED' && review.rejectReason ? `사유: ${review.rejectReason}` : undefined} />
        ) : null}
        {e.manage && review?.kind === 'CHANGE' && review.status === 'REVIEW' ? <ChangeCard title="검수 중인 수정 내용" before={fieldsOf(e)} after={e.manage.form} /> : null}
        <Hero
          name={e.title}
          sub={[EVENT_KINDS[e.kind], ...(e.genres.length ? e.genres.map((g) => GENRES[g]) : ['모든 장르'])].join(', ')}
          badge={badgeOf(e)}
          photo={e.posters[0]?.thumbnailUrl}
          photoLabel="포스터 크게 보기"
          photoNote={e.posters.length > 1 ? `${e.posters.length}장` : undefined}
          onPhoto={() => setViewing(true)}
        />
        <InfoCards items={cardsOf(e, copyAddress)} />
        <Notes event={e} />
        {e.source ? <Source event={e} source={e.source} onPoster={() => setViewing(true)} /> : null}
        {reviewing && e.paid && e.manage?.form.applyMethod === 'IN_APP' ? <AccountCheck eventId={eventId} /> : null}
        <Body text={e.description} />
        <Body title="라인업" text={e.lineup} />
        <Body title="참가 자격" text={e.eligibility} />
        <Body title="유의사항" text={e.notes} />
        {isPublic && !reviewing ? (
          <View style={{ flexDirection: 'row' }}>
            {e.status === 'PUBLISHED' ? <RoundAction icon="heart" label={`좋아요 ${e.likeCount}`} on={e.likedByMe} onPress={toggleLike} /> : null}
            <RoundAction icon="comment" label={`댓글 ${e.commentCount}`} onPress={toComments} />
          </View>
        ) : null}
        {isPublic && !reviewing ? <Comments event={e} loggedIn={!!me.data} onOpen={toComments} /> : null}
        {e.source && isPublic ? <Button variant="plain" label="주최자이신가요? 수정이나 내림 요청하기" onPress={() => contactUs(`SCENE 행사 수정 요청: ${e.title}`)} /> : null}
      </ScrollView>
      {reporting ? <ReportSheet title="행사" target={{ type: 'EVENT', id: eventId }} onClose={() => setReporting(false)} /> : null}
      {viewing ? <PhotoViewer photos={e.posters} label={`${e.title} 포스터`} onClose={() => setViewing(false)} /> : null}
    </Screen>
  );
}

/** 외부 신청 마감이 지났나. 신청 방식이 검수 중이면 마감만 먼저 와 있을 수 있어 방식도 본다 */
const externalClosed = (e: EventDetail) => e.applyMethod === 'EXTERNAL' && !!e.externalClosesAt && Date.parse(e.externalClosesAt) <= Date.now();

/** 포스터 위 배지: 취소 · 지난 행사 · 신청 마감이 먼저다 */
function badgeOf(e: EventDetail): string | undefined {
  if (e.status === 'CANCELED') return '취소된 행사';
  if (e.status !== 'PUBLISHED') return manageStatus(e.status).split(',')[0];
  if (Date.parse(e.endsAt) <= Date.now()) return '지난 행사';
  if (externalClosed(e)) return '사전 예매 종료';
  const closesAt = e.applyMethod === 'EXTERNAL' ? e.externalClosesAt : e.apply?.closesAt;
  if (e.apply?.state === 'CLOSED' || e.apply?.state === 'FULL') return '신청 마감';
  if (closesAt) {
    const left = dDay(closesAt);
    // 일주일 안이면 남은 날, 멀면 날짜
    if (left) return `신청 마감 ${left === 'D-day' || Number(left.slice(2)) <= 7 ? left : monthDay(seoulDate(closesAt))}`;
  }
  return e.manage?.manageable ? '공개 중' : undefined;
}

/** 정보 카드. 관리하는 사람에게는 참가비 대신 신청 현황 · 마감 */
function cardsOf(e: EventDetail, copyAddress: () => void): Info[] {
  const { club, nickname } = e.host;
  const tickets = e.apply?.tickets ?? [];
  const seats = seatsLabel(tickets) ?? `${tickets.reduce((sum, t) => sum + (t.appliedCount ?? 0), 0)}명`;
  const fee = e.source?.priceNote ? e.source.priceNote : !e.paid ? '무료' : tickets.length ? tickets.map((t) => `${t.name} ${priceLabel(t.price)}`).join(', ') : '유료';
  const host: Info = { icon: 'club', label: '주최', value: club?.name ?? nickname ?? '(탈퇴한 회원)', onPress: club ? () => router.push(`/clubs/${club.clubId}`) : undefined };
  const running = e.manage?.manageable && e.status === 'PUBLISHED' && tickets.length > 0;
  return [
    { icon: 'events', label: '일시', value: whenLabel(e) },
    { icon: 'place', label: '장소', value: `${e.placeName}\n${e.address}`, onPress: copyAddress, hint: '주소 복사' },
    ...(running
      ? ([
          { icon: 'club', label: '신청 현황', value: seats, onPress: () => router.push(`/events/${e.eventId}/applicants`) },
          { icon: 'clock', label: '신청 마감', value: e.apply?.closesAt ? eventLabel(e.apply.closesAt) : '행사 시작까지' },
        ] satisfies Info[])
      : [host, { icon: 'ticket', label: '참가비', value: fee } satisfies Info]),
    ...(e.instagramUrl && !e.source ? [{ icon: 'share', label: '출처', value: '인스타그램에서 보기', onPress: () => openLink(e.instagramUrl) } satisfies Info] : []),
  ];
}

/** 모은 행사의 큰 포스터와 출처 · 원본 링크 */
function Source({ event: e, source, onPoster }: { event: EventDetail; source: NonNullable<EventDetail['source']>; onPoster: () => void }) {
  const poster = e.posters[0];
  return (
    <View style={{ gap: space.sm }}>
      {poster ? (
        <Pressable accessibilityRole="imagebutton" accessibilityLabel="포스터 전체 화면으로 보기" onPress={onPoster}>
          <Image source={{ uri: poster.url }} resizeMode="contain" style={{ width: '100%', aspectRatio: 4 / 5, borderRadius: radius.lg, backgroundColor: color.fill }} />
        </Pressable>
      ) : null}
      {source.url ? (
        <Text accessibilityRole="link" onPress={() => openLink(source.url)} style={[type.note, { color: color.sub }]}>
          {`${poster ? '포스터 출처' : '출처'}: ${e.host.nickname}, `}
          <Text style={[type.note, { color: color.text, textDecorationLine: 'underline' }]}>{isInstagram(source.url) ? '인스타그램 원본 보기' : '원본 보기'}</Text>
        </Text>
      ) : null}
    </View>
  );
}

/** 카드 아래 안내 */
function Notes({ event: e }: { event: EventDetail }) {
  const closed = e.status !== 'PUBLISHED' || Date.parse(e.endsAt) <= Date.now();
  const applyClosed = externalClosed(e);
  const lines = [
    !closed && e.applyMethod === 'EXTERNAL' && !applyClosed && (isInstagram(e.externalUrl) ? '신청 방법은 인스타그램 게시물에서 확인해 주세요.' : '신청은 주최자의 신청 페이지에서 해요.'),
    !closed && applyClosed && (e.onsiteAlso ? '사전 예매 종료, 현장 접수만 가능해요.' : '사전 예매가 끝났어요.'),
    !closed && e.applyMethod === 'ONSITE' && '신청은 현장에서 받아요.',
    !closed && !applyClosed && e.applyMethod !== 'ONSITE' && e.onsiteAlso && '현장에서도 신청할 수 있어요.',
    !closed && e.apply?.closesAt && e.apply.state === 'OPEN' && `신청은 ${eventLabel(e.apply.closesAt)}까지 받아요.`,
    !closed && !applyClosed && e.applyMethod === 'EXTERNAL' && e.externalClosesAt && `신청은 ${eventLabel(e.externalClosesAt)}까지 받아요.`,
    e.source && `SCENE이 공개된 게시물을 보고 정리한 행사예요. ${monthDay(e.source.checkedOn)}에 확인했어요. 바뀔 수 있으니 신청 전에 원본을 확인해 주세요.`,
    deviceIsNotSeoul() && '시각은 모두 서울 시각이에요.',
  ].filter((v): v is string => !!v);
  return lines.length ? <Note>{lines.join(' ')}</Note> : null;
}

/** 첫 댓글 하나와 댓글 화면으로 가는 버튼 */
function Comments({ event: e, loggedIn, onOpen }: { event: EventDetail; loggedIn: boolean; onOpen: () => void }) {
  const first = useEventComments(e.eventId, e.commentCount > 0).data?.items?.find((c) => !c.deleted && !c.blocked);
  const canWrite = loggedIn && e.status === 'PUBLISHED';
  if (!e.commentCount) {
    return canWrite ? (
      <View>
        <Note>아직 댓글이 없어요. 첫 댓글을 남겨보세요.</Note>
        <Button variant="plain" label="댓글 입력하기" onPress={onOpen} />
      </View>
    ) : null;
  }
  return (
    <View>
      {first ? <Row title={first.author?.nickname ?? '(탈퇴한 회원)'} sub={first.body} right={null} onPress={onOpen} /> : null}
      <Button variant="plain" label={canWrite ? '댓글 모두 보기, 입력하기' : '댓글 모두 보기'} onPress={onOpen} />
    </View>
  );
}

/** 상세 본문에서 검수 대상 8칸만 (수정본과 견주기) */
const fieldsOf = (e: EventDetail) => ({
  startsAt: e.startsAt,
  endsAt: e.endsAt,
  region: e.region,
  placeName: e.placeName,
  address: e.address,
  applyMethod: e.applyMethod,
  onsiteAlso: e.onsiteAlso,
  externalUrl: e.externalUrl,
});

function Body({ title, text }: { title?: string; text?: string }) {
  return text ? (
    <View style={{ gap: space.xs }}>
      {title ? <Text style={type.section}>{title}</Text> : null}
      <Text selectable style={[type.prose, { color: color.sub }]}>
        {text}
      </Text>
    </View>
  ) : null;
}

function Notice({ title, sub }: { title: string; sub?: string }) {
  return (
    <Card>
      <Text style={type.bodyStrong}>{title}</Text>
      {sub ? <CardSub>{sub}</CardSub> : null}
    </Card>
  );
}

/** 아래 버튼. 관리하는 사람에게는 관리가 먼저고, 신청도 할 수 있다 */
function ApplyBar({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const manage = () => router.push(`/events/${e.eventId}/manage`);
  const ended = Date.parse(e.endsAt) <= Date.now();
  // 모은 행사는 서비스 관리자 모두가 관리하므로, 관리자도 회원이 보는 버튼을 그대로 본다
  if (e.manage?.manageable && e.source) {
    return (
      <>
        <Button variant="plain" label="행사 관리하기" onPress={manage} />
        <ApplyBar event={{ ...e, manage: undefined }} loggedIn={loggedIn} />
      </>
    );
  }
  if (e.manage?.manageable) {
    const canApply = e.status === 'PUBLISHED' && !ended && e.applyMethod === 'IN_APP' && (e.apply?.mine || e.apply?.state === 'OPEN');
    return (
      <>
        {canApply ? e.apply?.mine ? <InAppApply event={e} loggedIn /> : <Button variant="plain" label="나도 신청하기" onPress={() => router.push(`/events/${e.eventId}/apply`)} /> : null}
        <Button label="행사 관리하기" onPress={manage} />
      </>
    );
  }
  if (e.status !== 'PUBLISHED') return null;
  if (ended) return <Button label="끝난 행사예요" onPress={() => undefined} disabled />;
  switch (e.applyMethod) {
    case 'EXTERNAL':
      // 마감 뒤에도 원본은 볼 수 있게 (참가 마감 뒤 관람 예매만 받는 행사도 있다)
      if (externalClosed(e)) return <Button variant="secondary" label="원본 보기" onPress={() => openLink(e.instagramUrl ?? e.externalUrl)} />;
      return <Button label={isInstagram(e.externalUrl) ? '인스타그램에서 확인하기' : '신청 페이지 열기'} onPress={() => openLink(e.externalUrl)} />;
    case 'ONSITE':
      return null;
    default:
      return <InAppApply event={e} loggedIn={loggedIn} />;
  }
}

const CLOSED = { PREPARING: '신청 준비 중이에요', CLOSED: '신청이 마감됐어요', FULL: '정원이 모두 찼어요' } as const;

/** 앱 안 신청: 신청하기 · 신청함(취소) · 받지 않는 까닭 */
function InAppApply({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  const cancel = useCancelApplication(e.eventId);
  const apply = e.apply;
  if (!apply) return null;
  const mine = apply.mine && apply.tickets.find((t) => t.ticketId === apply.mine?.ticketId);
  if (apply.mine) {
    const paid = !!mine && mine.price > 0;
    const doCancel = async () => {
      const refund = paid ? '환불은 주최자에게 직접 받아야 해요. ' : '';
      if (!(await confirm('신청을 취소할까요?', `${refund}자리가 다른 사람에게 넘어갈 수 있고, 한 행사에는 세 번까지만 신청할 수 있어요.`, '취소하기'))) return;
      try {
        await cancel.mutateAsync();
        notify('신청을 취소했어요', paid ? '주최자에게 취소했다고 알렸어요.' : undefined);
      } catch (error) {
        notify('취소하지 못했어요', messageOf(error));
      }
    };
    const closed = !!apply.closesAt && Date.parse(apply.closesAt) <= Date.now();
    return (
      <>
        <Note>{`신청했어요${mine ? `, ${mine.name}` : ''}${closed ? ', 마감이 지나 앱에서 취소할 수 없어요' : ''}`}</Note>
        {closed ? null : <Button variant="soft" label="신청 취소하기" onPress={doCancel} busy={cancel.isPending} />}
      </>
    );
  }
  if (apply.state !== 'OPEN') return <Button label={CLOSED[apply.state]} onPress={() => undefined} disabled />;
  return (
    <Button
      label={loggedIn ? ['신청하기', seatsLabel(apply.tickets)].filter(Boolean).join(', ') : '로그인하고 신청하기'}
      onPress={() => (loggedIn ? router.push(`/events/${e.eventId}/apply`) : loginThenReturn(`/events/${e.eventId}`))}
    />
  );
}
