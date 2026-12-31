import { router, useLocalSearchParams } from 'expo-router';
import type { ReactNode } from 'react';
import { messageOf } from '../api/errors';
import { Finished } from '../ui/blocks';
import { Button, ErrorState, Header, Loading, Screen } from '../ui/kit';
import { canManage, isOwner, myPermissions, useClub, type ClubPreview } from './api';
import type { Permission } from './codes';
import { ManageTabs } from './ManageTabs';

/** 관리 화면들이 함께 쓰는 값: 주소의 동아리 · 내 권한 */
export function useManaged() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const club = useClub(clubId);
  return { clubId, club, perms: myPermissions(club.data), owner: isOwner(club.data) };
}

/** ST-16 권한 없음 */
export function NoAccess({ clubId, owner }: { clubId: string; owner?: boolean }) {
  return (
    <Finished icon="shield" title="볼 권한이 없어요" action={<Button variant="secondary" label="동아리 홈으로 돌아가기" onPress={() => router.dismissTo(`/club?clubId=${clubId}`)} />}>
      {owner ? '소유자만 볼 수 있어요.' : '이 화면을 쓰는 역할이 있어야 해요.'}
    </Finished>
  );
}

/**
 * 권한이 없으면 화면 대신 한 줄. 버튼을 보일지만 정하고, 판정은 서버가 매 요청 다시 한다
 * need: 필요한 권한, 'owner'면 소유자만
 */
export function ManageScreen({
  title,
  club,
  need,
  right,
  footer,
  form,
  children,
}: {
  title: string;
  club: { data?: ClubPreview; error: unknown; isPending: boolean; refetch: () => unknown };
  need: Permission | 'owner';
  /** 헤더 오른쪽 · 아래 고정 버튼 (권한이 있을 때만 보인다) */
  right?: ReactNode;
  footer?: ReactNode;
  /** 폼과 상세는 넓은 본문에서도 720까지만 (표 목록은 넓게) */
  form?: boolean;
  children: ReactNode;
}) {
  if (club.isPending) return <Loading />;
  const allowed = need === 'owner' ? isOwner(club.data) : myPermissions(club.data).has(need);
  return (
    <Screen narrow={form} footer={club.data && allowed ? footer : undefined}>
      <Header title={title} right={club.data && allowed ? right : undefined} />
      {club.data && canManage(club.data) ? <ManageTabs clubId={club.data.clubId} /> : null}
      {club.data ? null : <ErrorState message={messageOf(club.error)} onRetry={() => void club.refetch()} />}
      {club.data && !allowed ? <NoAccess clubId={club.data.clubId} owner={need === 'owner'} /> : null}
      {club.data && allowed ? children : null}
    </Screen>
  );
}
