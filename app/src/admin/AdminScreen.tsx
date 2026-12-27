import type { ReactNode } from 'react';
import { messageOf } from '../api/errors';
import { useMe } from '../auth/session';
import { Empty, ErrorState, Header, Loading, Screen } from '../ui/kit';

export function useIsAdmin(): boolean {
  return !!useMe().data?.serviceAdmin;
}

/** 서비스 관리자 화면의 틀. 관리자가 아니면 내용을 그리지 않는다 (서버도 막는다) */
export function AdminScreen({ title, footer, children }: { title: string; footer?: ReactNode; children: ReactNode }) {
  const me = useMe();
  if (me.isPending) return <Loading />;
  const admin = !!me.data?.serviceAdmin;
  return (
    <Screen footer={admin ? footer : undefined}>
      <Header title={title} />
      {admin ? children : !me.data && me.isError ? <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} /> : <Empty title="볼 수 없는 화면이에요" />}
    </Screen>
  );
}
