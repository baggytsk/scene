/**
 * 디자인 토큰 — 색 · 글꼴 · 글자 크기 · 간격 · 반경. 화면 파일은 색 코드 · 크기를 직접 쓰지 않고 여기 이름만 쓴다.
 *
 * 두 층: palette(원색) → color(쓰임). 디자인 확정본이 오면 palette와 accent만 바꾼다.
 * 지금 값은 그레이스케일 화면 새 판(12/24)이다. 보조 글은 흰 면 · 회색 면 모두에서 대비 4.5:1을 넘는다.
 * 라이트 고정 (다크 모드 없음, app.json userInterfaceStyle: light).
 */
import { Platform } from 'react-native';

/**
 * 회색 바탕 규칙 (웹은 scene.css도 같다)
 * - surface(옅은 회색): 정보를 묶는 상자
 * - fill(회색): 고른 메뉴 · 칩 · 아이콘 칸 · 검색 칸 · 자리 표시 · 누를 수 없는 버튼
 * - 웹의 입력 칸과 보조 버튼은 흰 바탕에 테두리(control)
 */
const web = Platform.OS === 'web';

export const palette = {
  white: '#FFFFFF',
  black: '#0A0A0A',
  grey50: '#F9FAFB',
  grey100: '#F2F4F6',
  grey200: '#E5E8EB',
  grey300: '#D1D6DB',
  grey400: '#8B95A1',
  grey500: '#7A8494',
  grey600: '#5C6775',
  grey700: '#4E5968',
  grey800: '#333D4B',
  grey900: '#191F28',
  red: '#D92D20',
  redDeep: '#B42318',
  redSoft: '#FDECEC',
  green: '#137333',
  greenSoft: '#E6F4EA',
  rust: '#C4320A',
  rustSoft: '#FDECEA',
  amber: '#B54708',
  amberSoft: '#FFF4E5',
  greyBlue: '#EEF1F4',
  kakao: '#FEE500',
  appleBlack: '#000000',
  googleText: '#1F1F1F',
  googleLine: '#747775',
  blue: '#1B58B8',
  blueBright: '#1B64DA',
  blueSoft: '#E8F1FD',
  scarlet: '#C4281F',
  heart: '#E5484D',
  greenBright: '#1E9E4A',
  yellow: '#C98A00',
  yellowSoft: '#FFF6DB',
  yellowDeep: '#805300',
  pink: '#E1306C',
  pinkSoft: '#FDEEF4',
  pinkLight: '#FF8AB5',
} as const;

export const color = {
  /** 화면 바탕 */
  bg: palette.white,
  /** 카드 면 */
  surface: palette.grey50,
  /** 입력 · 꺼진 칩 · 보조 버튼 */
  fill: palette.grey100,
  /** 배지 · 다른 팀 예약 · 사진 자리 */
  fillStrong: palette.grey200,
  /** 큰 사진 자리 (포스터 · 대표 사진) */
  photo: palette.grey300,
  /** 아직 고르지 않은 사진 · 없는 대표 사진 자리 */
  photoEmpty: web ? palette.grey100 : palette.grey300,
  /** 목록 구분선 · 시간표 칸 선 */
  line: palette.grey100,
  /** 탭 바 위 선 */
  lineStrong: palette.grey200,
  /** 안 고른 동그라미 · 필터 칩 · 시트 손잡이 */
  outline: palette.grey300,
  /** 웹의 입력 칸 · 보조 버튼 테두리 */
  control: palette.grey400,
  text: palette.grey900,
  /** 보조 글 */
  sub: palette.grey600,
  /** 사진 자리의 글자 · 아이콘처럼 더 진한 보조 */
  subStrong: palette.grey700,
  /** 글자 금지. 줄 끝 › · 시간표 점선처럼 3:1이면 되는 곳만 */
  faint: palette.grey500,
  primary: palette.grey900,
  onPrimary: palette.white,
  /** 잉크 바탕 위 보조 글 */
  subOnPrimary: palette.grey300,
  /** 잉크 바탕 위 장식 (웹) */
  primarySoft: palette.grey800,
  /** 포인트 색 자리. 확정 전까지 잉크 */
  accent: palette.grey900,
  /** 탈퇴 · 삭제 · 확인 창의 되돌릴 수 없는 버튼 · 입력 오류만. 그 밖의 취소 · 거절은 검정이나 회색 버튼 */
  danger: palette.red,
  /** 연한 빨강 바탕 위 글자 (대비 4.5 이상) */
  onDangerSoft: palette.redDeep,
  dangerSoft: palette.redSoft,
  /** 상태 색은 배지에만: 신청함 · 오늘 마감 · 마감 가까움 · 보통 */
  applied: palette.green,
  appliedSoft: palette.greenSoft,
  urgent: palette.rust,
  urgentSoft: palette.rustSoft,
  soon: palette.amber,
  soonSoft: palette.amberSoft,
  badgeSoft: palette.greyBlue,
  /** 행사: 지금 되는 것 · 7일 안에 끝나는 것 */
  able: palette.blue,
  ableSoft: palette.blueSoft,
  hot: palette.scarlet,
  hotSoft: palette.redSoft,
  /** 켠 스위치 · 켠 스크랩 */
  on: palette.blueBright,
  like: palette.heart,
  /** 참가 자격: 맞음 · 확인 필요 */
  fit: palette.greenBright,
  fitSoft: palette.greenSoft,
  ask: palette.yellow,
  askSoft: palette.yellowSoft,
  onAsk: palette.yellowDeep,
  /** 인스타그램으로 가는 곳의 아이콘 */
  instagram: palette.pink,
  instagramSoft: palette.pinkSoft,
  onPrimaryInstagram: palette.pinkLight,
  /** 사진 위의 버튼과 포스터 뒤 흐린 바탕 */
  overPhoto: 'rgba(0, 0, 0, 0.28)',
  overPhotoStrong: 'rgba(0, 0, 0, 0.5)',
  posterShade: 'rgba(0, 0, 0, 0.38)',
  /** 대표 사진 위쪽. 밝은 사진에서도 시계와 버튼이 보이게 */
  /** 시작 · 로그인 바탕 (앱 아이콘과 같은 검정) · 그 위의 보조 글 · 오류 글 */
  stage: palette.black,
  onStageSub: palette.grey300,
  onStageError: palette.pinkLight,
  /** 로그인 배경이 아래로 갈수록 바탕에 묻힌다 */
  stageFade: 'linear-gradient(rgba(10, 10, 10, 0.3), rgba(10, 10, 10, 0) 25%, rgba(10, 10, 10, 0.1) 60%, rgba(10, 10, 10, 0.9))',
  coverShade: 'linear-gradient(rgba(0, 0, 0, 0.45), rgba(0, 0, 0, 0))',
  kakao: palette.kakao,
  onKakao: palette.grey900,
  apple: palette.appleBlack,
  onGoogle: palette.googleText,
  googleLine: palette.googleLine,
  /** 시트 · 확인 창 뒤 */
  scrim: 'rgba(25, 31, 40, 0.45)',
} as const;

/** Pretendard 3굵기. 굵기는 fontWeight가 아니라 글꼴 이름으로 고른다 (사용자 글꼴은 플랫폼마다 fontWeight 결과가 다름) */
export const font = {
  medium: 'Pretendard-Medium',
  semibold: 'Pretendard-SemiBold',
  bold: 'Pretendard-Bold',
} as const;

/** 웹은 글꼴을 받는 동안 기기 글꼴로 보인다 */
const family = (name: string) => (web ? `${name}, -apple-system, BlinkMacSystemFont, "Segoe UI", "Malgun Gothic", sans-serif` : name);

/** fontWeight 값 → 글꼴 이름 (kit Text가 빠뜨린 fontWeight를 바꿀 때) */
export function fontFor(weight: string | number | undefined): string {
  const w = weight === 'bold' ? 700 : weight === 'normal' || weight === undefined ? 500 : Number(weight);
  if (w >= 700) return family(font.bold);
  if (w >= 600) return family(font.semibold);
  return family(font.medium);
}

/** 자간은 모두 글자 크기의 -2% */
const t = (fontFamily: string, fontSize: number, lineHeight: number) => ({ fontFamily: family(fontFamily), fontSize, lineHeight, letterSpacing: -0.02 * fontSize });

/** 글자 단계 (Figma 값 그대로) */
export const type = {
  title: t(font.bold, 24, 32),
  /** 로그인 화면 'SCENE.' · 문구 */
  logo: t(font.bold, 32, 40),
  slogan: t(font.bold, 26, 35),
  /** 로그인 화면의 큰 문구 */
  stage: t(font.bold, 30, 40),
  /** 탭 화면 위 이름 ('SCENE.' · 동아리 이름) */
  brand: t(font.bold, 25, 32),
  pageTitle: t(font.bold, 21, 26),
  /** 행사 상세의 이름 */
  eventTitle: t(font.bold, 24, 32),
  /** 행사 상세의 가격 */
  amount: t(font.bold, 17, 22),
  /** 홈의 오늘 일정 시각 */
  clock: t(font.bold, 30, 38),
  /** 로그인 버튼. 애플 공식 버튼이 높이에 맞춰 정하는 글자 크기와 같게 */
  login: t(font.semibold, 16, 24),
  section: t(font.semibold, 17, 22),
  /** 홈과 검색 결과의 묶음 제목 */
  sectionLarge: t(font.bold, 19, 24),
  headerTitle: t(font.bold, 18, 24),
  /** 시트 · 확인 창 제목 */
  sheetTitle: t(font.bold, 18, 24),
  /** 날짜 칸 · 오늘 카드의 숫자 */
  number: t(font.bold, 22, 26),
  /** 이니셜 */
  initial: t(font.bold, 20, 26),
  personName: t(font.bold, 20, 26),
  rowTitle: t(font.semibold, 16, 22),
  /** 탐색 목록의 행사 이름 · 달력 아래 줄의 이름 */
  eventRow: t(font.bold, 15, 20),
  dayRow: t(font.bold, 14, 19),
  rowSub: t(font.medium, 13, 18),
  /** 메뉴 줄 (이름 · 값) */
  menu: t(font.medium, 15, 20),
  input: t(font.medium, 16, 22),
  body: t(font.medium, 15, 24),
  bodyStrong: t(font.semibold, 15, 20),
  button: t(font.semibold, 16, 20),
  label: t(font.medium, 14, 18),
  labelStrong: t(font.semibold, 14, 18),
  /** 여러 줄 설명 (확인 창 · 시트 · 본문) */
  prose: t(font.medium, 14, 22),
  /** 목록 아래 · 버튼 위 안내 */
  note: t(font.medium, 13, 21),
  segment: t(font.medium, 13.5, 18),
  segmentOn: t(font.semibold, 13.5, 18),
  caption: t(font.medium, 13, 18),
  captionStrong: t(font.semibold, 13, 18),
  /** 배지 · 날짜 칸 요일 · 정보 카드 이름 */
  tiny: t(font.semibold, 12, 16),
  tinySub: t(font.medium, 12, 16),
  tab: t(font.semibold, 11, 13),
  /** 시간표 블록 (이름 · 시간) */
  gridName: t(font.semibold, 12, 16),
  gridHours: t(font.medium, 10.5, 14),
  micro: t(font.semibold, 11, 14),
  /** 달력 아래 줄의 시각 · 장소 */
  meta: t(font.medium, 11, 15),
} as const;

export const space = { xs: 4, sm: 8, md: 12, lg: 16, xl: 20, /** 탐색 쪽 화면의 좌우 여백 */ explore: 20, /** 웹은 넓은 화면의 여백 */ page: web ? 24 : 20, /** 홈과 동아리의 묶음 사이 */ part: 24, xxl: 32 } as const;

export const radius = { sm: 8, md: 12, field: 16, lg: 16, xl: 20, sheet: 24, pill: 999 } as const;

/** 크기 (높이 · 아이콘) */
export const size = { button: 56, /** 로그인 버튼 셋 (카카오 · 구글 · 애플) */ buttonLogin: 48, /** 아래 바의 버튼 */ buttonBar: 52, buttonSm: 36, buttonMd: 48, fab: 52, fabRound: 48, chipSm: 32, filter: 40, tabBar: 64, field: 56, chip: 44, badge: 28, check: 24, icon: 24, iconMd: 22, iconSm: 20, iconXs: 16, touch: 44, thumb: 56, /** 홈 · 검색의 행사 줄 포스터 */ poster: 48, posterTall: 64, /** 홈의 가로 줄 포스터 */ posterRail: 150, /** 시작 화면 · 로그인 화면의 로고 */ logo: 132, logoSm: 52, /** 동아리 대표 사진 */ cover: 256, avatarLg: 96 } as const;
