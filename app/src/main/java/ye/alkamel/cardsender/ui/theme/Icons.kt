package ye.alkamel.cardsender.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.SettingsApplications
import androidx.compose.material.icons.rounded.AccountBalance
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ConfirmationNumber
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PendingActions
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SimCard
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WorkspacePremium

/**
 * Single Cohesive Iconography Registry for «الكامل-مبيعات».
 * Uses Material Rounded exclusively (plus Outlined only for inactive BottomNav tabs).
 */
object AlKamelIcons {
    // Navigation
    val NavDashboardActive = Icons.Rounded.Home
    val NavDashboardInactive = Icons.Outlined.Dashboard
    val NavInventoryActive = Icons.Rounded.Layers
    val NavInventoryInactive = Icons.Outlined.Inventory2
    val NavSalesActive = Icons.Rounded.ShoppingCart
    val NavSalesInactive = Icons.AutoMirrored.Outlined.ReceiptLong
    val NavOperationsActive = Icons.Rounded.PendingActions
    val NavOperationsInactive = Icons.Outlined.PendingActions
    val NavServicesActive = Icons.Rounded.GridView
    val NavServicesInactive = Icons.Outlined.SettingsApplications

    // Directional (RTL AutoMirrored)
    val Back = Icons.AutoMirrored.Rounded.ArrowBack
    val Chevron = Icons.AutoMirrored.Rounded.KeyboardArrowRight
    val Send = Icons.AutoMirrored.Rounded.Send

    // Theme & Quick Actions
    val DarkMode = Icons.Rounded.DarkMode
    val LightMode = Icons.Rounded.LightMode
    val Bolt = Icons.Rounded.Bolt
    val Bank = Icons.Rounded.AccountBalance

    // Domain Features
    val Card = Icons.Rounded.ConfirmationNumber
    val AddCard = Icons.Rounded.AddCircle
    val AttachFile = Icons.Rounded.AttachFile
    val MoveCards = Icons.Rounded.SwapHoriz
    val Categories = Icons.Rounded.Category
    val Prefixes = Icons.Rounded.Tag
    val StockAlert = Icons.Rounded.NotificationsActive
    val SimCard = Icons.Rounded.SimCard

    val Sales = Icons.Rounded.ShoppingCart
    val SalesReport = Icons.Rounded.BarChart
    val Calendar = Icons.Rounded.CalendarMonth
    val Analytics = Icons.Rounded.AutoGraph
    val Subscribers = Icons.Rounded.Groups
    val Collection = Icons.Rounded.Payments
    val Notifications = Icons.Rounded.Notifications
    val Share = Icons.AutoMirrored.Rounded.Send
    val Premium = Icons.Rounded.WorkspacePremium

    val Maintenance = Icons.Rounded.PowerSettingsNew
    val Queue = Icons.Rounded.PendingActions
    val SmsArchive = Icons.Rounded.Forum
    val SmsTemplate = Icons.Rounded.Sms
    val CustomFormats = Icons.Rounded.Tune

    val Loans = Icons.Rounded.AccountBalanceWallet
    val Rewards = Icons.Rounded.CardGiftcard
    val Contest = Icons.Rounded.EmojiEvents
    val Unavailable = Icons.Rounded.NotificationsOff
    val AlternateNumbers = Icons.Rounded.Link

    val Backup = Icons.Rounded.Backup
    val Restore = Icons.Rounded.Restore
    val Battery = Icons.Rounded.BatteryChargingFull
    val License = Icons.Rounded.VerifiedUser
    val Key = Icons.Rounded.Key
    val Support = Icons.Rounded.SupportAgent
    val DesignSystem = Icons.Rounded.Palette

    // Common Actions & States
    val Search = Icons.Rounded.Search
    val Menu = Icons.Rounded.Menu
    val Trend = Icons.AutoMirrored.Rounded.TrendingUp
    val Clear = Icons.Rounded.Close
    val Refresh = Icons.Rounded.Refresh
    val Edit = Icons.Rounded.Edit
    val Delete = Icons.Rounded.DeleteOutline
    val Copy = Icons.Rounded.ContentCopy
    val Success = Icons.Rounded.CheckCircle
    val Warning = Icons.Rounded.WarningAmber
    val Error = Icons.Rounded.ErrorOutline
    val Info = Icons.Rounded.Info
}
