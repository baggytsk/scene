import * as Clipboard from 'expo-clipboard';
import { router, useLocalSearchParams } from 'expo-router';
import { Linking, ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../../api/errors';
import { loginThenReturn } from '../../../auth/returnTo';
import { useMe } from '../../../auth/session';
import { GENRES, REGIONS } from '../../../club/codes';
import { useCancelApplication, useEvent, useLikeEvent, type EventDetail } from '../../../event/api';
import { EVENT_KINDS, manageStatus, priceLabel, seatLabel, seatsLabel } from '../../../event/codes';
import { PhotoPager } from '../../../PhotoPager';
import { ApproveBar, ChangeCard, RejectBox } from '../../../event/ReviewBar';
import { dDay, deviceIsNotSeoul, eventLabel, eventRangeLabel } from '../../../reservation/seoul';
import { shareLink } from '../../../share/shareLink';
import { Button, Card, CardSub, Empty, ErrorState, Header, Icon, IconButton, InfoRow, Loading, Row, Screen, Sub, Text, Title, confirm, goBackOr, notify } from '../../../ui/kit';
import { color, size, space, type } from '../../../ui/tokens';

/** S-23 행사 상세. 공유 링크(/e/…) · 알림이 여기로 온다. 비로그인도 본다 */
export default function EventScreen() {
  const { eventId } = useLocalSearchParams<{ eventId: string }>();
  const me = useMe();
  const event = useEvent(eventId);
  const like = useLikeEvent(eventId);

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
  const left = e.status === 'PUBLISHED' && e.apply?.closesAt ? dDay(e.apply.closesAt) : undefined;
  // 공개 전에는 받은 사람이 열 수 없다
  const share = e.status === 'PUBLISHED' ? e.shareUrl : undefined;

  return (
    <Screen footer={reviewing && review ? <ApproveBar event={e} review={review} onDone={() => goBackOr('/admin/reviews')} /> : <ApplyBar event={e} loggedIn={!!me.data} />}>
      <Header title={reviewing ? '검수' : '행사 상세'} onBack={() => goBackOr('/events')} right={share ? <IconButton icon="share" name="공유" onPress={() => void shareLink(e.title, share)} /> : undefined} />
      <ScrollView showsVerticalScrollIndicator={false} keyboardShouldPersistTaps="handled" contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        {e.status === 'CANCELED' ? <Notice title="취소된 행사예요" /> : null}
        {!reviewing && e.manage && e.status !== 'PUBLISHED' && e.status !== 'CANCELED' ? (
          <Notice title={manageStatus(e.status, review)} sub={review?.status === 'REJECTED' && review.rejectReason ? `사유: ${review.rejectReason}` : undefined} />
        ) : null}
        {e.manage && review?.kind === 'CHANGE' && review.status === 'REVIEW' ? <ChangeCard title="검수 중인 수정 내용" before={fieldsOf(e)} after={e.manage.form} /> : null}
        <PhotoPager photos={e.posters} label={`${e.title} 포스터`} />
        <View style={{ gap: space.sm }}>
          <Title>{e.title}</Title>
          <Sub>{[EVENT_KINDS[e.kind], ...e.genres.map((g) => GENRES[g]), e.paid ? '유료' : '무료', left && `신청 마감 ${left}`].filter(Boolean).join(', ')}</Sub>
        </View>
        <View>
          <InfoRow label="일시" value={eventRangeLabel(e.startsAt, e.endsAt)} />
          <InfoRow label="장소" value={`${REGIONS[e.region]} ${e.placeName}`} />
          <InfoRow label="주소" value={e.address} badge="복사" onPress={copyAddress} />
          {e.apply?.tickets.map((t) => (
            <InfoRow key={t.ticketId} label={t.name} value={`${priceLabel(t.price)}, ${seatLabel(t)}`} />
          ))}
          {e.apply?.closesAt && e.apply.tickets.length ? <InfoRow label="신청 마감" value={eventLabel(e.apply.closesAt)} /> : null}
          <Host host={e.host} />
        </View>
        {deviceIsNotSeoul() ? <Sub>시각은 모두 서울 시각이에요</Sub> : null}
        <Body text={e.description} />
        <Body title="라인업" text={e.lineup} />
        <Body title="참가 자격" text={e.eligibility} />
        <Body title="유의사항" text={e.notes} />
        <View>
          {e.status === 'PUBLISHED' ? <Row title={`좋아요 ${e.likeCount}`} onPress={toggleLike} right={<Icon name="heart" size={size.iconSm} color={e.likedByMe ? color.danger : color.faint} />} /> : null}
          {e.status === 'PUBLISHED' || e.status === 'CANCELED' ? <Row title={`댓글 ${e.commentCount}`} onPress={() => router.push(`/events/${eventId}/comments`)} /> : null}
          {e.instagramUrl ? <Row title="인스타그램에서 보기" onPress={() => open(e.instagramUrl)} /> : null}
          {e.manage?.manageable ? <Row title="행사 관리" sub={manageStatus(e.status, review)} onPress={() => router.push(`/events/${eventId}/manage`)} /> : null}
        </View>
        {reviewing && review ? <RejectBox event={e} review={review} onDone={() => goBackOr('/admin/reviews')} /> : null}
      </ScrollView>
    </Screen>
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

/** 서버가 http · https만 받지만 여는 쪽에서도 한 번 더 본다 */
function open(url: string | undefined) {
  if (url && /^https?:\/\//i.test(url)) {
    Linking.openURL(url).catch(() => notify('링크를 열지 못했어요', url));
  }
}

function Host({ host }: { host: EventDetail['host'] }) {
  const club = host.club;
  return <InfoRow label="주최" value={club?.name ?? host.nickname ?? '(탈퇴한 회원)'} onPress={club ? () => router.push(`/clubs/${club.clubId}`) : undefined} />;
}

function Body({ title, text }: { title?: string; text?: string }) {
  return text ? (
    <View style={{ gap: space.xs }}>
      {title ? <Text style={type.section}>{title}</Text> : null}
      <Text selectable style={[type.label, { lineHeight: 22, color: color.sub }]}>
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

/** 아래 신청 자리 */
function ApplyBar({ event: e, loggedIn }: { event: EventDetail; loggedIn: boolean }) {
  if (e.status !== 'PUBLISHED') return null;
  if (Date.parse(e.endsAt) <= Date.now()) {
    return <Button label="끝난 행사예요" onPress={() => undefined} disabled />;
  }
  switch (e.applyMethod) {
    case 'EXTERNAL':
      return (
        <>
          {e.onsiteAlso ? <Sub>현장에서도 신청할 수 있어요</Sub> : null}
          <Button label="신청 페이지 열기" onPress={() => open(e.externalUrl)} />
        </>
      );
    case 'ONSITE':
      return <Sub>신청은 현장에서 받아요</Sub>;
    default:
      return <InAppApply event={e} loggedIn={loggedIn} />;
  }
}

const CLOSED = { PREPARING: '신청 준비 중이에요', CLOSED: '접수가 끝났어요', FULL: '정원이 모두 찼어요' } as const;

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
      if (!(await confirm('신청을 취소할까요?', `${refund}자리가 다른 사람에게 넘어갈 수 있고, 한 행사에는 세 번까지만 신청할 수 있어요.`, '신청 취소'))) return;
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
        <Sub>{`신청했어요${mine ? `, ${mine.name}` : ''}${closed ? ', 마감이 지나 앱에서 취소할 수 없어요' : ''}`}</Sub>
        {closed ? null : <Button variant="secondary" label="신청 취소" onPress={doCancel} busy={cancel.isPending} />}
      </>
    );
  }
  const onsite = e.onsiteAlso ? <Sub>현장에서도 신청할 수 있어요</Sub> : null;
  if (apply.state !== 'OPEN') {
    return (
      <>
        {onsite}
        <Button label={CLOSED[apply.state]} onPress={() => undefined} disabled />
      </>
    );
  }
  return (
    <>
      {onsite}
      <Button
        label={loggedIn ? ['신청하기', seatsLabel(apply.tickets)].filter(Boolean).join(', ') : '로그인하고 신청하기'}
        onPress={() => (loggedIn ? router.push(`/events/${e.eventId}/apply`) : loginThenReturn(`/events/${e.eventId}`))}
      />
    </>
  );
}
