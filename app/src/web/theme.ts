import { color, palette } from '../ui/tokens';

/**
 * 웹 색 · 글꼴. 정본은 ui/tokens.ts이고, 여기서 CSS 변수로 바꿔 scene.css가 쓴다.
 * scene.css에는 색 코드를 쓰지 않는다. 포인트 색은 tokens.ts의 accent 한 곳만 바꾸면 앱과 웹이 같이 바뀐다.
 */

/** 웹 목업 확정값. 상태 색은 배지에만 쓴다 */
const WEB_ONLY = {
  /** 오늘 마감 · 탈퇴 · 삭제 · 입력 오류만 */
  danger: '#C81E1E',
  'danger-soft': '#FDECEA',
  /** 입력 · 버튼 테두리 */
  control: color.control,
  /** 사진이 없는 자리의 그라데이션 */
  shade: '#6B7684',
  green: palette.green,
  'green-soft': palette.greenSoft,
  /** 승인 대기 중 · 검수 대기 · 반납 확인 대기 */
  yellow: '#7A5C00',
  'yellow-soft': '#FFF4CC',
  /** 마감 D-1부터 D-3까지 */
  orange: palette.amber,
  'orange-soft': '#FFF1E5',
};

const VARS = {
  bg: color.bg,
  ink: color.text,
  'ink-2': color.primarySoft,
  'on-ink': color.onPrimary,
  'on-ink-sub': color.subOnPrimary,
  'on-ink-body': color.lineStrong,
  body: color.subStrong,
  muted: color.sub,
  line: color.lineStrong,
  surface: color.fill,
  card: color.surface,
  accent: color.accent,
  kakao: color.kakao,
  'on-kakao': color.onKakao,
  'on-google': color.onGoogle,
  'google-line': color.googleLine,
  'shade-dark': palette.grey700,
  scrim: color.scrim,
  /** 고른 탭 아래 그림자 (잉크 12%) */
  shadow: `${color.text}1F`,
  ...WEB_ONLY,
};

// Metro는 웹에서 글꼴 파일을 주소로 준다 (루트의 useFonts가 받은 것과 같은 주소라 한 번만 내려받는다)
const WEIGHTS: [number, unknown][] = [
  [500, require('../../assets/fonts/Pretendard-Medium.otf')],
  [600, require('../../assets/fonts/Pretendard-SemiBold.otf')],
  [700, require('../../assets/fonts/Pretendard-Bold.otf')],
];
const urlOf = (asset: unknown) => (typeof asset === 'string' ? asset : (asset as { uri: string }).uri);

/** 문서에 한 번 넣는다 */
export function installTheme() {
  if (typeof document === 'undefined' || document.getElementById('scene-theme')) return;
  const style = document.createElement('style');
  style.id = 'scene-theme';
  style.textContent = [
    // 다크 모드는 아직 없다: 기기가 어두운 설정이어도 밝은 화면
    `:root{color-scheme:light;${Object.entries(VARS)
      .map(([name, value]) => `--${name}:${value}`)
      .join(';')}}`,
    ...WEIGHTS.map(([weight, asset]) => `@font-face{font-family:Pretendard;font-weight:${weight};font-display:swap;src:url("${urlOf(asset)}") format("opentype")}`),
  ].join('\n');
  document.head.appendChild(style);
}
