import { FlatList } from 'react-native';
import { messageOf } from '../../api/errors';
import { useBlocks, useSetBlock } from '../../report/api';
import { monthDay, seoulDate } from '../../reservation/seoul';
import { ListLoading } from '../../ui/blocks';
import { Avatar, Button, Empty, ErrorState, Header, Row, Screen, confirm, notify } from '../../ui/kit';

/** S-58 차단 목록 */
export default function Blocks() {
  const blocks = useBlocks();
  const set = useSetBlock();
  const unblock = async (userId: string, name: string) => {
    if (!(await confirm(`${name}님의 차단을 풀까요?`, '이 회원의 글과 댓글이 다시 보여요.', '풀기', 'primary'))) return;
    set.mutate({ userId, on: false }, { onError: (e) => notify('차단을 풀지 못했어요', messageOf(e)) });
  };
  return (
    <Screen>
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
                left={<Avatar uri={item.photoUrl} name={name} />}
                title={name}
                sub={`${monthDay(seoulDate(item.blockedAt))} 차단`}
                right={<Button variant="plain" label="풀기" onPress={() => void unblock(item.userId, name)} />}
              />
            );
          }}
          ListEmptyComponent={<Empty title="차단한 회원이 없어요">글이나 댓글의 더 보기에서 차단할 수 있어요.</Empty>}
          refreshing={blocks.isRefetching}
          onRefresh={() => void blocks.refetch()}
        />
      )}
    </Screen>
  );
}
