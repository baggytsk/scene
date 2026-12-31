import { Redirect } from 'expo-router';
import { useState } from 'react';
import { ScrollView, View } from 'react-native';
import { ApiError, messageOf } from '../../api/errors';
import { useMe } from '../../auth/session';
import { isWeb } from '../../auth/tokens';
import { useChooseNotification, useNotificationSettings, usePushSetting, type NotificationCategory } from '../../notification/api';
import { DeadlineSwitch } from '../../notification/DeadlineSwitch';
import { enableOnDevice } from '../../notification/push';
import { ErrorState, ErrorText, Header, Loading, MenuCard, Note, Screen, Section, SwitchRow } from '../../ui/kit';
import { space } from '../../ui/tokens';
import { ProfileShell, useWebWide } from '../../me/ProfileShell';

type Line = { category: NotificationCategory; label: string; sub: string };
const GROUPS: { title: string; rows: Line[] }[] = [
  { title: '행사', rows: [{ category: 'EVENT_NEWS', label: '신청한 행사 소식', sub: '변경과 취소. 표시한 행사도 알려 드려요' }] },
  {
    title: '동아리',
    rows: [
      { category: 'CLUB_NOTICE', label: '동아리 공지', sub: '새 공지와 공지 일정 변경' },
      { category: 'RESERVATION', label: '예약', sub: '승인, 거절, 취소, 시작과 끝' },
    ],
  },
  { title: '활동', rows: [{ category: 'COMMENT', label: '댓글', sub: '내 글의 댓글과 답글' }] },
];

/** 알림 설정. 끄면 폰 알림만 오지 않고 알림함에는 쌓인다 */
export default function NotificationSettings() {
  const me = useMe();
  const push = usePushSetting();
  const settings = useNotificationSettings();
  const choose = useChooseNotification();
  const [enabling, setEnabling] = useState(false);
  const [pushError, setPushError] = useState<string>();
  const wide = useWebWide();
  if (me.isPending) return <Loading />;
  // 회원 정보를 못 읽은 것은 로그아웃이 아니다
  if (!me.data) {
    if (me.isError) {
      return (
        <ProfileShell><Screen wide={isWeb}>
          <Header title="알림 설정" />
          <ErrorState message={messageOf(me.error)} onRetry={() => void me.refetch()} />
        </Screen></ProfileShell>
      );
    }
    return <Redirect href="/login" />;
  }

  const pushOn = push.isPending ? push.variables : me.data.pushEnabled;
  // 켤 때는 폰 권한부터 받는다 (거절하면 설정으로 안내하고 서버 값은 그대로). 진행 중에는 다시 누르지 못한다
  const togglePush = async (on: boolean) => {
    if (enabling || push.isPending) return;
    setPushError(undefined);
    if (!on) {
      push.mutate(on);
      return;
    }
    setEnabling(true);
    try {
      if (await enableOnDevice()) {
        push.mutate(on);
      }
    } catch (e) {
      setPushError(messageOf(e));
    } finally {
      setEnabling(false);
    }
  };
  // 종류별 설정 주소가 없는 앞 버전 서버
  const settingsOldServer = settings.error instanceof ApiError && settings.error.problem.status === 404;
  const enabled = (category: NotificationCategory) =>
    choose.isPending && choose.variables.category === category ? choose.variables.enabled : !!settings.data?.items.find((i) => i.category === category)?.enabled;
  return (
    <ProfileShell><Screen wide={isWeb}>
      <Header title="알림 설정" />
      <ScrollView contentContainerStyle={{ gap: space.lg, paddingBottom: space.xxl }}>
        {isWeb ? (
          <Note>{pushOn ? '폰 알림은 SCENE 앱에서 받을 수 있어요.' : '지금은 폰 알림이 모두 꺼져 있어요. SCENE 앱의 알림 설정에서 켜면 아래에서 고른 대로 와요.'}</Note>
        ) : (
          <View style={{ gap: space.sm }}>
            <MenuCard>
              <SwitchRow label="알림 받기" value={pushOn} faint={enabling || push.isPending} onChange={togglePush} />
            </MenuCard>
            <ErrorText>{pushError ?? (push.isError ? messageOf(push.error) : undefined)}</ErrorText>
          </View>
        )}
        {settings.data ? (
          <View style={{ gap: space.sm }}>
            <View style={wide ? { flexDirection: 'row', flexWrap: 'wrap', alignItems: 'flex-start', gap: space.xl } : undefined}>
            {GROUPS.map((g) => (
              <View key={g.title} style={wide ? { flexBasis: 300, flexGrow: 1 } : undefined}>
                <Section title={g.title} />
                {g.rows.map((r) => (
                  <SwitchRow
                    key={r.category}
                    label={r.label}
                    sub={r.sub}
                    faint={!pushOn || (choose.isPending && choose.variables.category === r.category)}
                    value={enabled(r.category)}
                    onChange={(on) => {
                      if (choose.isPending) return;
                      choose.mutate({ category: r.category, enabled: on });
                    }}
                  />
                ))}
                {g.title === '행사' ? <DeadlineSwitch faint={!pushOn} /> : null}
              </View>
            ))}
            </View>
            <ErrorText>{choose.isError ? messageOf(choose.error) : undefined}</ErrorText>
            <Note>
              {(isWeb || pushOn ? '' : '알림 받기를 켜면 고른 대로 와요. ') + '꺼도 알림함에서는 볼 수 있어요. 마감 알림은 끄면 알림함에도 오지 않아요. 가입 결과, 운영, 신고, 서비스 공지는 따로 끌 수 없어요.'}
            </Note>
          </View>
        ) : settings.isPending ? (
          <Loading />
        ) : settingsOldServer ? (
          <Note>종류별 알림 설정은 아직 이 서버에서 쓸 수 없어요.</Note>
        ) : (
          <ErrorState message={messageOf(settings.error)} onRetry={() => void settings.refetch()} />
        )}
      </ScrollView>
    </Screen></ProfileShell>
  );
}
