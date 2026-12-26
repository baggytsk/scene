import { router, useLocalSearchParams } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isGone } from '../../board/labels';
import { publishedLabel, useNotice, useNoticeActions } from '../../notice/api';
import { NoticeBody } from '../../notice/NoticeBody';
import { Badge, Button, Empty, ErrorState, Header, IconButton, InfoRow, Loading, Screen, Sheet, Sub, Title, afterSheet, confirm, goBackOr, notify } from '../../ui/kit';
import { space } from '../../ui/tokens';

const LIST = '/notifications?tab=notice';

/** 서비스 공지 하나. 로그인하지 않아도 읽는다. 중요 공지 알림이 여기로 온다 */
export default function NoticeScreen() {
  const { noticeId } = useLocalSearchParams<{ noticeId: string }>();
  const notice = useNotice(noticeId);
  const admin = !!useMe().data?.serviceAdmin;
  const { remove } = useNoticeActions();
  const [menu, setMenu] = useState(false);
  const back = () => goBackOr(LIST);

  if (notice.isPending) return <Loading />;
  const n = notice.data;
  if (!n || isGone(notice.error)) {
    return (
      <Screen>
        <Header title="공지" onBack={back} />
        {isGone(notice.error) ? (
          <Empty title="볼 수 없는 공지예요" action={<Button label="전체 공지 보기" onPress={() => router.replace(LIST)} />}>
            내렸거나 없는 공지예요.
          </Empty>
        ) : (
          <ErrorState message={messageOf(notice.error)} onRetry={() => void notice.refetch()} />
        )}
      </Screen>
    );
  }

  const takeDown = async () => {
    if (!(await confirm('공지를 내릴까요?', '아무도 볼 수 없게 되고 다시 올릴 수 없어요. 약관이 바뀌는 공지는 시행일이 지날 때까지 두어야 해요.', '내리기', 'danger'))) return;
    try {
      await remove.mutateAsync(n.noticeId);
      back();
    } catch (e) {
      notify('다시 해 주세요', messageOf(e));
    }
  };

  return (
    <Screen>
      <Header title="공지" onBack={back} right={admin ? <IconButton icon="more" name="더 보기" onPress={() => setMenu(true)} /> : undefined} />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        <View style={{ gap: space.sm }}>
          {n.important ? (
            <View style={{ flexDirection: 'row' }}>
              <Badge label="중요" />
            </View>
          ) : null}
          <Title>{n.title}</Title>
          <Sub>{publishedLabel(n.publishedAt) + (n.editedAt ? `\n${publishedLabel(n.editedAt)}에 고침` : '')}</Sub>
        </View>
        <NoticeBody>{n.body}</NoticeBody>
      </ScrollView>
      {menu ? (
        <Sheet title="공지 관리" message={n.important ? '중요 공지는 고칠 수 없어요. 틀렸으면 내리고 새로 올려 주세요.' : undefined} onClose={() => setMenu(false)}>
          <View>
            {n.important ? null : (
              <InfoRow
                label="고치기"
                onPress={() => {
                  setMenu(false);
                  router.push(`/admin/notices/${n.noticeId}`);
                }}
              />
            )}
            <InfoRow
              label="내리기"
              onPress={() => {
                setMenu(false);
                afterSheet(() => void takeDown());
              }}
            />
          </View>
        </Sheet>
      ) : null}
    </Screen>
  );
}
