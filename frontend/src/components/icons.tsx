import {
  AlertTriangle,
  ArrowLeft,
  ArrowRight,
  Banknote,
  BarChart3,
  Bell,
  Check,
  CheckCircle2,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  ChevronsLeft,
  ChevronsRight,
  Circle,
  Download,
  ExternalLink,
  FileText,
  Image,
  Info,
  Layers,
  LayoutDashboard,
  LogOut,
  type LucideIcon,
  type LucideProps,
  Menu,
  Minus,
  Moon,
  MoreHorizontal,
  Package,
  Pencil,
  Plus,
  Printer,
  Receipt,
  RefreshCw,
  Search,
  Settings,
  ShieldCheck,
  ShoppingBag,
  Sun,
  Trash2,
  TrendingUp,
  Truck,
  Undo2,
  UserPlus,
  Users,
  X,
  XCircle,
} from 'lucide-react'

/**
 * The app's icons: lucide-react only (docs/UI.md §4.4), behind stable names so swapping one is a
 * one-line change. 16px and stroke 1.75 by default; always decorative (aria-hidden): the visible
 * text or the button's aria-label carries the meaning.
 */
function icon(Lucide: LucideIcon) {
  function AppIcon({ size = 16, strokeWidth = 1.75, ...rest }: LucideProps) {
    return <Lucide size={size} strokeWidth={strokeWidth} aria-hidden="true" focusable="false" className="shrink-0" {...rest} />
  }
  AppIcon.displayName = `Icon(${Lucide.displayName ?? 'lucide'})`
  return AppIcon
}

// Navigation
export const HomeIcon = icon(LayoutDashboard)
export const ChartIcon = icon(BarChart3)
export const ProfitIcon = icon(TrendingUp)
export const OrdersIcon = icon(ShoppingBag)
export const TruckIcon = icon(Truck)
export const ReturnIcon = icon(Undo2)
export const UsersIcon = icon(Users)
export const BoxIcon = icon(Package)
export const LayersIcon = icon(Layers)
export const CashIcon = icon(Banknote)
export const ReceiptIcon = icon(Receipt)
export const ShieldIcon = icon(ShieldCheck)
export const SettingsIcon = icon(Settings)
export const BellIcon = icon(Bell)

// Actions
export const PlusIcon = icon(Plus)
export const SearchIcon = icon(Search)
export const TrashIcon = icon(Trash2)
export const EditIcon = icon(Pencil)
export const UserPlusIcon = icon(UserPlus)
export const DownloadIcon = icon(Download)
export const PrintIcon = icon(Printer)
export const RefreshIcon = icon(RefreshCw)
export const ExternalLinkIcon = icon(ExternalLink)
export const LogoutIcon = icon(LogOut)
export const MoreIcon = icon(MoreHorizontal)

// Chrome
export const MenuIcon = icon(Menu)
export const CloseIcon = icon(X)
export const ArrowLeftIcon = icon(ArrowLeft)
export const ArrowRightIcon = icon(ArrowRight)
export const ChevronDownIcon = icon(ChevronDown)
export const ChevronLeftIcon = icon(ChevronLeft)
export const ChevronRightIcon = icon(ChevronRight)
export const CollapseIcon = icon(ChevronsLeft)
export const ExpandIcon = icon(ChevronsRight)
export const SunIcon = icon(Sun)
export const MoonIcon = icon(Moon)
export const CheckIcon = icon(Check)
export const MinusIcon = icon(Minus)
export const DotIcon = icon(Circle)

// Content
export const ImageIcon = icon(Image)
export const FileIcon = icon(FileText)

// Feedback
export const InfoIcon = icon(Info)
export const SuccessIcon = icon(CheckCircle2)
export const WarningIcon = icon(AlertTriangle)
export const ErrorIcon = icon(XCircle)
