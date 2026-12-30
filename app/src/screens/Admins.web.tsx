import { router } from 'expo-router';
import { useState, type FormEvent } from 'react';
import { useIsAdmin } from '../admin/AdminScreen';
import { useAdminActions, useAdminCandidate, useServiceAdmins, type ServiceAdminItem } from '../admin/api';
import { ApiError, messageOf } from '../api/errors';
import { useMe, useRefreshMe } from '../auth/session';
import { monthDay, seoulDate } from '../reservation/seoul';
import { AdminGate } from '../web/AdminGate';
import { ask } from '../web/dialog';
import { Avatar, Empty, Failed, ListLoading } from '../web/parts';

const day = (iso: string) => `${seoulDate(iso).slice(0, 4)}년 ${monthDay(seoulDate(iso))}`;

/** 웹 서비스 관리자 목록 · 추가 · 빼기. 마지막 한 명은 뺄 수 없다 */
export default function Admins() {
  const me = useMe();
  const refreshMe = useRefreshMe();
  const admins = useServiceAdmins(useIsAdmin());
  const { grant, revoke } = useAdminActions();
  const [text, setText] = useState('');
  // 정확히 같은 닉네임만 찾으므로 치는 동안이 아니라 찾기를 누를 때
  const [asked, setAsked] = useState('');
  const found = useAdminCandidate(asked);
  const [error, setError] = useState<string>();
  const current = asked !== '' && asked === text.trim();
  const person = current ? found.data : undefined;
  const nobody = current && found.error instanceof ApiError && found.error.problem.status === 404;
  const already = admins.data?.items.some((a) => a.userId === person?.userId);
  const last = (admins.data?.items.length ?? 0) <= 1;

  const run = async (work: () => Promise<unknown>) => {
    setError(undefined);
    try {
      await work();
      return true;
    } catch (e) {
      setError(messageOf(e));
      return false;
    }
  };
  const add = async () => {
    const user = person;
    if (!user) return;
    if (!(await ask('관리자로 추가할까요?', `${user.nickname}님이 행사 검수, 신고 처리, 공지, 관리자 추가까지 모두 할 수 있게 돼요.`, '추가하기'))) return;
    if (await run(() => grant.mutateAsync(user.userId))) {
      setText('');
      setAsked('');
    }
  };
  const remove = async (a: ServiceAdminItem) => {
    const mine = a.userId === me.data?.publicId;
    if (
      !(await ask(
        mine ? '나를 관리자에서 뺄까요?' : '관리자에서 뺄까요?',
        mine ? '바로 관리 화면을 볼 수 없게 돼요. 다시 하려면 다른 관리자가 추가해야 해요.' : `${a.nickname}님은 바로 관리 화면을 볼 수 없게 돼요.`,
        '빼기',
      ))
    )
      return;
    if ((await run(() => revoke.mutateAsync(a.userId))) && mine) {
      router.navigate('/my');
      void refreshMe();
    }
  };
  const search = (e: FormEvent) => {
    e.preventDefault();
    setAsked(text.trim());
  };

  return (
    <AdminGate title="서비스 관리자" current="/admin/admins">
      <section aria-label="관리자 추가">
        <div className="section-head">
          <h2>관리자 추가</h2>
        </div>
        <form className="big-search" role="search" onSubmit={search} style={{ maxWidth: 560 }}>
          <input
            value={text}
            onChange={(e) => setText(e.target.value)}
            placeholder="닉네임 전체"
            aria-label="추가할 사람의 닉네임"
            autoCapitalize="none"
            autoCorrect="off"
            maxLength={50}
          />
          <button className="secondary" type="submit" disabled={!text.trim() || found.isFetching}>
            찾기
          </button>
        </form>
        {person ? (
          <div className="menu-list" style={{ marginTop: 16 }}>
            <div className="menu-row">
              <Avatar url={person.photoUrl} name={person.nickname} />
              <span className="menu-main">
                <b>{person.nickname}</b>
                <span>{[`${day(person.joinedAt)} 가입`, ...person.clubs].join(', ')}</span>
              </span>
              {already ? (
                <span className="badge soft">이미 관리자예요</span>
              ) : (
                <button className="primary" type="button" disabled={grant.isPending} onClick={() => void add()}>
                  {grant.isPending ? '추가하는 중' : '추가'}
                </button>
              )}
            </div>
          </div>
        ) : null}
        {nobody ? (
          <p className="hint" style={{ marginTop: 12 }}>{`닉네임이 '${asked}'인 회원이 없어요. 닉네임 전체를 정확히 적어 주세요.`}</p>
        ) : current && found.isError ? (
          <p className="err" role="alert">
            {messageOf(found.error)}
          </p>
        ) : null}
      </section>
      {error ? (
        <p className="err" role="alert" style={{ marginTop: 16 }}>
          {error}
        </p>
      ) : null}
      <section aria-label="지금 관리자" style={{ marginTop: 40 }}>
        <div className="section-head">
          <h2>지금 관리자</h2>
        </div>
        {admins.isPending ? (
          <ListLoading what="관리자를" />
        ) : !admins.data ? (
          <Failed error={admins.error} onRetry={() => void admins.refetch()} />
        ) : !admins.data.items.length ? (
          <Empty icon="shield" title="관리자가 없어요" />
        ) : (
          <>
            <div className="menu-list">
              {admins.data.items.map((a) => (
                <div className="menu-row" key={a.userId}>
                  <span className="menu-main">
                    <b>{a.userId === me.data?.publicId ? `${a.nickname} (나)` : a.nickname}</b>
                    <span>{[a.grantedBy ? `${a.grantedBy}님이 추가` : '', day(a.grantedAt)].filter(Boolean).join(', ')}</span>
                  </span>
                  {last ? (
                    <span className="badge soft">마지막 관리자라 뺄 수 없어요</span>
                  ) : (
                    <button
                      className="secondary"
                      type="button"
                      disabled={revoke.isPending && revoke.variables === a.userId}
                      onClick={() => void remove(a)}
                    >
                      빼기
                    </button>
                  )}
                </div>
              ))}
            </div>
            {last ? <p className="hint">서비스 관리자가 한 명만 남으면 뺄 수 없어요. 먼저 다른 관리자를 추가해 주세요.</p> : null}
          </>
        )}
      </section>
    </AdminGate>
  );
}
