import { Redirect } from 'expo-router';
import { ScrollView, View } from 'react-native';
import { messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useChooseNotification, useNotificationSettings, usePushSetting, type NotificationCategory } from '../../notification/api';
import { DeadlineSwitch } from '../../notification/DeadlineSwitch';
import { enableOnDevice } from '../../notification/push';
import { ErrorText, Header, Loading, MenuCard, Note, Screen, Section, SwitchRow } from '../../ui/kit';
import { space } from '../../ui/tokens';

const ROWS: { category: NotificationCategory; label: string; sub: string }[] = [
  { category: 'EVENT_NEWS', label: '행사 소식', sub: '신청한 행사의 변경과 취소' },
  { category: 'CLUB_NOTICE', label: '동아리 공지', sub: '새 공지와 공지 일정 변경' },
  { category: 'RESERVATION', label: '예약', sub: '승인, 거절, 취소, 시작과 끝' },
  { category: 'COMMENT', label: '댓글', sub: '내 글의 댓글과 답글' },
];

/** 알림 설정. 끄면 폰 알림만 오지 않고 알림함에는 쌓인다 */
export default function NotificationSettings() {
  const me = useMe();
  const push = usePushSetting();
  const settings = useNotificationSettings();
  const choose = useChooseNotification();
  if (me.isPending) return <Loading />;
  if (!me.data) return <Redirect href="/login" />;

  const pushOn = push.isPending ? push.variables : me.data.pushEnabled;
  // 켤 때는 폰 권한부터 받는다 (거절하면 설정으로 안내하고 서버 값은 그대로)
  const togglePush = async (on: boolean) => {
    if (!on || (await enableOnDevice())) push.mutate(on);
  };
  const enabled = (category: NotificationCategory) =>
    choose.isPending && choose.variables.category === category ? choose.variables.enabled : !!settings.data?.items.find((i) => i.category === category)?.enabled;
  return (
    <Screen>
      <Header title="알림 설정" />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        {isWeb ? (
          <Note>{pushOn ? '폰 알림은 SCENE 앱에서 받을 수 있어요.' : '지금은 폰 알림이 모두 꺼져 있어요. SCENE 앱의 알림 설정에서 켜면 아래에서 고른 대로 와요.'}</Note>
        ) : (
          <View style={{ gap: space.sm }}>
            <MenuCard>
              <SwitchRow label="알림 받기" value={pushOn} onChange={togglePush} />
            </MenuCard>
            <ErrorText>{push.isError ? messageOf(push.error) : undefined}</ErrorText>
          </View>
        )}
        {settings.data ? (
          <View style={{ gap: space.sm }}>
            <View>
              <Section title="받을 알림" />
              <MenuCard>
                {ROWS.map((r) => (
                  <SwitchRow key={r.category} label={r.label} sub={r.sub} faint={!pushOn} value={enabled(r.category)} onChange={(on) => choose.mutate({ category: r.category, enabled: on })} />
                ))}
                <DeadlineSwitch faint={!pushOn} />
              </MenuCard>
            </View>
            <ErrorText>{choose.isError ? messageOf(choose.error) : undefined}</ErrorText>
            <Note>
              {(isWeb || pushOn ? '' : '알림 받기를 켜면 고른 대로 와요. ') + '꺼도 알림함에서는 볼 수 있어요. 마감 알림은 끄면 알림함에도 오지 않아요. 가입 결과, 운영, 신고, 서비스 공지는 따로 끌 수 없어요.'}
            </Note>
          </View>
        ) : null}
      </ScrollView>
    </Screen>
  );
}
