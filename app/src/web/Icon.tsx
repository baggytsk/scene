import type { LucideIcon } from 'lucide-react';
import Ban from 'lucide-react/icons/ban';
import Bell from 'lucide-react/icons/bell';
import Bookmark from 'lucide-react/icons/bookmark';
import Calendar from 'lucide-react/icons/calendar';
import Camera from 'lucide-react/icons/camera';
import ChartColumn from 'lucide-react/icons/chart-column';
import Check from 'lucide-react/icons/check';
import ChevronDown from 'lucide-react/icons/chevron-down';
import ChevronLeft from 'lucide-react/icons/chevron-left';
import ChevronRight from 'lucide-react/icons/chevron-right';
import ChevronUp from 'lucide-react/icons/chevron-up';
import CircleAlert from 'lucide-react/icons/circle-alert';
import ClipboardCheck from 'lucide-react/icons/clipboard-check';
import Clock from 'lucide-react/icons/clock';
import Compass from 'lucide-react/icons/compass';
import Copy from 'lucide-react/icons/copy';
import DoorOpen from 'lucide-react/icons/door-open';
import Download from 'lucide-react/icons/download';
import Ellipsis from 'lucide-react/icons/ellipsis';
import ExternalLink from 'lucide-react/icons/external-link';
import CalendarDays from 'lucide-react/icons/calendar-days';
import Minus from 'lucide-react/icons/minus';
import FileText from 'lucide-react/icons/file-text';
import Flag from 'lucide-react/icons/flag';
import Heart from 'lucide-react/icons/heart';
import House from 'lucide-react/icons/house';
import ImageIcon from 'lucide-react/icons/image';
import Landmark from 'lucide-react/icons/landmark';
import List from 'lucide-react/icons/list';
import Lock from 'lucide-react/icons/lock';
import LogOut from 'lucide-react/icons/log-out';
import Mail from 'lucide-react/icons/mail';
import MapPin from 'lucide-react/icons/map-pin';
import Megaphone from 'lucide-react/icons/megaphone';
import MessageSquare from 'lucide-react/icons/message-square';
import Package from 'lucide-react/icons/package';
import Pin from 'lucide-react/icons/pin';
import Pencil from 'lucide-react/icons/pencil';
import Plus from 'lucide-react/icons/plus';
import Search from 'lucide-react/icons/search';
import Send from 'lucide-react/icons/send';
import Share2 from 'lucide-react/icons/share-2';
import Shield from 'lucide-react/icons/shield';
import SlidersHorizontal from 'lucide-react/icons/sliders-horizontal';
import Settings from 'lucide-react/icons/settings';
import Ticket from 'lucide-react/icons/ticket';
import Trash2 from 'lucide-react/icons/trash-2';
import Upload from 'lucide-react/icons/upload';
import User from 'lucide-react/icons/user';
import UserCheck from 'lucide-react/icons/user-check';
import UserPlus from 'lucide-react/icons/user-plus';
import Users from 'lucide-react/icons/users';
import X from 'lucide-react/icons/x';
import type { IconName } from '../ui/kit';

/** 앱 아이콘 이름 → 웹 아이콘. 앱에 이름이 늘면 여기서 타입 검사가 실패한다 */
const APP: Record<IconName, LucideIcon> = {
  back: ChevronLeft,
  next: ChevronRight,
  home: House,
  events: Calendar,
  club: Users,
  my: User,
  search: Search,
  bell: Bell,
  camera: Camera,
  plus: Plus,
  check: Check,
  close: X,
  more: Ellipsis,
  alert: CircleAlert,
  share: Share2,
  heart: Heart,
  heartOn: Heart,
  schedule: CalendarDays,
  minus: Minus,
  image: ImageIcon,
  clock: Clock,
  place: MapPin,
  filter: SlidersHorizontal,
  up: ChevronUp,
  down: ChevronDown,
  comment: MessageSquare,
  send: Send,
  lock: Lock,
  download: Download,
  ticket: Ticket,
  megaphone: Megaphone,
  copy: Copy,
  external: ExternalLink,
  explore: Compass,
  scrap: Bookmark,
  scrapOn: Bookmark,
  landmark: Landmark,
  clubTab: Landmark,
  door: DoorOpen,
  list: List,
  item: Package,
  post: FileText,
  report: Flag,
  pin: Pin,
  shield: Shield,
  trash: Trash2,
  block: Ban,
  chart: ChartColumn,
  logout: LogOut,
  joined: UserCheck,
  joining: UserPlus,
  mail: Mail,
  review: ClipboardCheck,
  upload: Upload,
  // 웹 아이콘 세트에는 상표 그림이 없다
  instagram: Camera,
  edit: Pencil,
  settings: SlidersHorizontal,
  gear: Settings,
};

/** 글자 옆 장식이라 낭독하지 않는다. 뜻은 버튼 글이나 aria-label로 */
export function Icon({ name, size = 20, filled }: { name: IconName; size?: number; filled?: boolean }) {
  const Glyph = APP[name];
  return <Glyph size={size} strokeWidth={2} fill={filled ? 'currentColor' : 'none'} aria-hidden />;
}

/** 카카오 로그인 버튼의 말풍선. 모양은 카카오 규정 */
export const KakaoMark = () => (
  <svg width={18} height={18} viewBox="0 0 18 18" fill="currentColor" aria-hidden>
    <path d="M9 .6C4.03.6 0 3.713 0 7.552c0 2.388 1.558 4.493 3.932 5.745l-.999 3.648c-.088.322.281.579.564.392l4.376-2.889c.37.036.745.056 1.127.056 4.97 0 9-3.112 9-6.952S13.97.6 9 .6Z" />
  </svg>
);

/** 구글이 나눠 주는 G 로고 그대로. 색과 비율을 바꾸지 않는다 */
const googleMark: unknown = require('../../assets/icons/google.png');
export const GoogleMark = () => <img src={typeof googleMark === 'string' ? googleMark : (googleMark as { uri: string }).uri} width={20} height={20} alt="" />;
