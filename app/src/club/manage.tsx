import { useLocalSearchParams } from 'expo-router';
import type { ReactNode } from 'react';
import { messageOf } from '../api/errors';
import { Finished } from '../ui/blocks';
import { ErrorText, Header, Loading, Screen } from '../ui/kit';
import { isOwner, myPermissions, useClub, type ClubPreview } from './api';
import type { Permission } from './codes';

/** 관리 화면들이 함께 쓰는 값: 주소의 동아리 · 내 권한 */
export function useManaged() {
  const { clubId } = useLocalSearchParams<{ clubId: string }>();
  const club = useClub(clubId);
  return { clubId, club, perms: myPermissions(club.data), owner: isOwner(club.data) };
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
  children,
}: {
  title: string;
  club: { data?: ClubPreview; error: unknown; isPending: boolean };
  need: Permission | 'owner';
  /** 헤더 오른쪽 · 아래 고정 버튼 (권한이 있을 때만 보인다) */
  right?: ReactNode;
  footer?: ReactNode;
  children: ReactNode;
}) {
  if (club.isPending) return <Loading />;
  const allowed = need === 'owner' ? isOwner(club.data) : myPermissions(club.data).has(need);
  return (
    <Screen footer={club.data && allowed ? footer : undefined}>
      <Header title={title} right={club.data && allowed ? right : undefined} />
      {club.error ? <ErrorText>{messageOf(club.error)}</ErrorText> : null}
      {club.data && !allowed ? <Finished icon="lock" title={need === 'owner' ? '소유자만 볼 수 있어요' : '운영진만 볼 수 있어요'}>이 화면을 쓰는 역할이 있어야 해요.</Finished> : null}
      {club.data && allowed ? children : null}
    </Screen>
  );
}

