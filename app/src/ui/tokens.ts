/**
 * 디자인 토큰 — 색 · 글꼴 · 글자 크기 · 간격 · 반경. 화면 파일은 색 코드 · 크기를 직접 쓰지 않고 여기 이름만 쓴다.
 *
 * 두 층: palette(원색) → color(쓰임). 디자인 확정본이 오면 palette와 accent만 바꾼다.
 * 지금 값은 그레이스케일 화면(12/23)이고, 글자 대비(WCAG AA 4.5:1)를 못 넘는 곳만 한 단계 진하게 했다.
 * 라이트 고정 (다크 모드 없음, app.json userInterfaceStyle: light).
 */

export const palette = {
  white: '#FFFFFF',
  grey50: '#F9FAFB',
  grey100: '#F2F4F6',
  grey200: '#E5E8EB',
  grey300: '#D1D6DB',
  grey400: '#B0B8C1',
  grey500: '#8B95A1',
  grey600: '#6B7684',
  grey700: '#4E5968',
  grey800: '#333D4B',
  grey900: '#191F28',
  red: '#CD2B31',
  redSoft: '#FDECEC',
  kakao: '#FEE500',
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
  /** 목록 구분선 · 시간표 칸 선 */
  line: palette.grey100,
  text: palette.grey900,
  /** 흰 바탕 위 보조 글 (4.62) */
  sub: palette.grey600,
  /** 회색 면(fill · surface · fillStrong) 위 보조 글 (5.78 이상) */
  subOnFill: palette.grey700,
  /** 글자 금지(3.04). 아이콘 · 꺼진 탭 아이콘 · 체크 테두리처럼 3:1이면 되는 곳만 */
  faint: palette.grey500,
  /** 줄 끝 › (꾸밈. 줄 전체가 버튼이라 뜻을 혼자 전하지 않는다) */
  chevron: palette.grey400,
  primary: palette.grey900,
  onPrimary: palette.white,
  /** 잉크 바탕 위 장식 (시작 화면) */
  primarySoft: palette.grey800,
  /** 포인트 색 자리. 확정 전까지 잉크 */
  accent: palette.grey900,
  danger: palette.red,
  dangerSoft: palette.redSoft,
  kakao: palette.kakao,
  onKakao: palette.grey900,
  /** 시트 · 확인 창 뒤 */
  scrim: 'rgba(25, 31, 40, 0.6)',
} as const;

/** Pretendard 3굵기. 굵기는 fontWeight가 아니라 글꼴 이름으로 고른다 (사용자 글꼴은 플랫폼마다 fontWeight 결과가 다름) */
export const font = {
  medium: 'Pretendard-Medium',
  semibold: 'Pretendard-SemiBold',
  bold: 'Pretendard-Bold',
} as const;

/** fontWeight 값 → 글꼴 이름 (kit Text가 빠뜨린 fontWeight를 바꿀 때) */
export function fontFor(weight: string | number | undefined): string {
  const w = weight === 'bold' ? 700 : weight === 'normal' || weight === undefined ? 500 : Number(weight);
  if (w >= 700) return font.bold;
  if (w >= 600) return font.semibold;
  return font.medium;
}

/** 자간은 모두 글자 크기의 -2% */
const t = (fontFamily: string, fontSize: number, lineHeight: number) => ({ fontFamily, fontSize, lineHeight, letterSpacing: -0.02 * fontSize });

/** 글자 단계 (Figma 값 그대로) */
export const type = {
  title: t(font.bold, 24, 32),
  splash: t(font.bold, 30, 40),
  /** 탭 화면 위 이름 ('SCENE.' · 동아리 이름) */
  brand: t(font.bold, 23, 32),
  pageTitle: t(font.bold, 21, 26),
  section: t(font.bold, 17, 22),
  headerTitle: t(font.bold, 17, 22),
  rowTitle: t(font.semibold, 16, 22),
  rowSub: t(font.medium, 13, 18),
  /** 메뉴 줄 (이름 · 값) */
  menu: t(font.medium, 15, 20),
  input: t(font.medium, 16, 22),
  body: t(font.medium, 15, 24),
  bodyStrong: t(font.semibold, 15, 24),
  button: t(font.semibold, 16, 20),
  label: t(font.medium, 14, 18),
  labelStrong: t(font.semibold, 14, 18),
  caption: t(font.medium, 13, 18),
  captionStrong: t(font.semibold, 13, 18),
  tab: t(font.medium, 11.5, 14),
  /** 시간표 블록 (이름 · 시간) */
  gridName: t(font.semibold, 12, 16),
  gridHours: t(font.medium, 10.5, 14),
  micro: t(font.semibold, 11, 12),
} as const;

export const space = { xs: 4, sm: 8, md: 12, lg: 16, xl: 20, page: 24, xxl: 32 } as const;

export const radius = { sm: 8, md: 12, field: 14, lg: 16, xl: 20, pill: 999 } as const;

/** 크기 (높이 · 아이콘) */
export const size = { button: 56, buttonSm: 36, fab: 52, field: 56, chip: 36, badge: 26, check: 26, icon: 24, iconSm: 20, iconXs: 16, touch: 44, avatar: 40, avatarLg: 96 } as const;
