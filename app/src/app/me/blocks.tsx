import { useState } from 'react';
import { FlatList } from 'react-native';
import { messageOf } from '../../api/errors';
import { useBlocks, useSetBlock } from '../../report/api';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Avatar, Chip, Empty, ErrorState, Header, Note, Row, Screen, confirm, notify } from '../../ui/kit';
import { ProfileShell } from '../../me/ProfileShell';
import { isWeb } from '../../auth/tokens';
import { Pull } from '../../ui/Pull';

/** S-58 차단 목록 */
export default function Blocks() {
  const blocks = useBlocks();
  const set = useSetBlock();
  const [busyId, setBusyId] = useState<string>();
  const unblock = async (userId: string, name: string) => {
    if (busyId) return;
    setBusyId(userId);
    try {
      if (!(await confirm(`${name}님의 차단을 풀까요?`, '이 회원의 글과 댓글이 다시 보여요.', '차단 해제', 'primary', '계속 차단하기'))) return;
      await set.mutateAsync({ userId, on: false });
    } catch (e) {
      notify('차단을 풀지 못했어요', messageOf(e));
    } finally {
      setBusyId(undefined);
    }
  };
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title="차단 목록" />
      {blocks.isPending ? (
        <ListLoading what="차단 목록을" left="round" />
      ) : !blocks.data ? (
        <ErrorState message={messageOf(blocks.error)} onRetry={() => void blocks.refetch()} />
      ) : (
        <FlatList
          data={blocks.data.items}
          keyExtractor={(b) => b.userId}
          renderItem={({ item }) => {
            const name = item.nickname ?? '(탈퇴한 회원)';
            return (
              <Row
                plain
                left={<Avatar uri={item.photoUrl} name={name} size={44} />}
                title={name}
                sub={`${monthDay(seoulDate(item.blockedAt))} 차단`}
                right={<Chip label={busyId === item.userId ? '해제 중' : '해제'} name={`${name} 차단 해제`} disabled={!!busyId} onPress={() => void unblock(item.userId, name)} />}
              />
            );
          }}
          ListEmptyComponent={<Empty icon="block" title="차단한 사람이 없어요">글이나 댓글의 더보기에서 차단할 수 있어요.</Empty>}
          ListFooterComponent={blocks.data.items.length ? <Note>상대에게 알리지 않고 글과 댓글을 숨겨요.</Note> : undefined}
          contentContainerStyle={{ flexGrow: 1 }}
          refreshControl={<Pull onRefresh={() => blocks.refetch()} />}
        />
      )}
    </Screen></ProfileShell>
  );
}
