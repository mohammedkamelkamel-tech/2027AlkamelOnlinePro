package ye.alkamel.cardsender

/**
 * Independent storage, database, SharedPreferences, WorkManager, notification,
 * and broadcast identifiers for «الكامل-مبيعات» (ye.alkamel.sales).
 *
 * These constants are permanently locked from v1.0.0 onward so future updates
 * install cleanly in-place without losing any user data and remain 100% isolated
 * from the legacy AlKamel apps.
 */
object StorageConstants {
    const val APP_DISPLAY_NAME = "الكامل اونلاين برو"
    const val ACTION_PREFIX = "ye.alkamel.sales"
    const val DEFAULT_CARD_SMS_TEMPLATE = "شبكة الكامل - كرت {السعر} ريال\nرقم الكرت👈"
    const val DEFAULT_CONTEST_PRIZE_SMS_TEMPLATE = "🎉 مبروك فوزك بمسابقة شبكة الكامل، رقم كرت الجائزة: [رقم_الكرت]"
    const val MAX_CARD_SMS_TEMPLATE_LENGTH = 44

    // Internal files under context.filesDir
    const val CARDS_ROOT_DIR = "alkamel_sales_cards"
    const val PENDING_QUEUE_FILE = "alkamel_sales_pending.queue"
    const val OPERATIONS_LOG_FILE = "alkamel_sales_operations.log"
    const val LOANS_LEDGER_FILE = "alkamel_sales_loans.csv"
    const val CREDITS_LEDGER_FILE = "alkamel_sales_credits.csv"
    const val CREDITS_HISTORY_FILE = "alkamel_sales_credits_history.csv"
    const val CONTEST_DATA_FILE = "alkamel_sales_contests.json"
    const val CONTEST_OUT_OF_WINDOW_FILE = "alkamel_sales_contest_out_of_window.json"
    const val CONTEST_GROUPS_FILE = "alkamel_sales_contest_groups.json"
    const val DELAYED_TRANSFERS_FILE = "alkamel_sales_delayed_transfers.json"

    // Independent SQLite database for read-only SMS archive
    const val SMS_ARCHIVE_DB_NAME = "alkamel_sales_sms_archive.db"
    const val SMS_ARCHIVE_BACKUP_DIR = "alkamel-sales-sms-backups"
    const val SMS_ARCHIVE_BACKUP_PREFIX = "alkamel-sales-sms-"

    // Independent SQLite database for Auto Wallets & Automatic Transfers
    const val AUTO_WALLET_DB_NAME = "alkamel_sales_auto_wallets.db"

    // Independent backup filenames
    const val FULL_BACKUP_PREFIX = "alkamel_sales_backup_"
    const val NUMBER_MAP_BACKUP_FILE = "alkamel_sales_number_jaib.txt"

    // Independent Notification Channel & WorkManager unique work names
    const val CHANNEL_LOW_STOCK = "alkamel_sales_low_stock"
    const val CHANNEL_BACKGROUND_SERVICE = "alkamel_sales_bg_service"
    const val CHANNEL_DELAYED_TRANSFERS = "alkamel_sales_delayed_transfers"
    const val CHANNEL_CONTEST_START = "alkamel_sales_contest_start"
    const val WORK_FULL_BACKUP = "alkamel_sales_12h_backup"
    const val WORK_SMS_ARCHIVE_SYNC = "alkamel_sales_sms_archive_sync"
    const val WORK_SMS_ARCHIVE_BACKUP = "alkamel_sales_sms_archive_backup"
    const val WORK_QUEUE_FLUSH = "alkamel_sales_queue_flush"
    const val WORK_BACKGROUND_WATCHDOG = "alkamel_sales_bg_watchdog"
    const val WORK_CONTEST_SETTLEMENT = "alkamel_sales_contest_settlement"

    // Independent SharedPreferences names
    const val PREF_LICENSE = "alkamel_sales_license"
    const val PREF_CARD_CATEGORIES = "alkamel_sales_categories"
    const val PREF_ALLOCATIONS_LEDGER = "alkamel_sales_allocations_ledger"
    const val PREF_CONFIRMED_SALE_COUNTS = "alkamel_sales_confirmed_counts"
    const val PREF_PROCESSED_SMS = "alkamel_sales_processed_sms"
    const val PREF_SERVICE_CONTROL = "alkamel_sales_service_control"
    const val PREF_MESSAGE_SETTINGS = "alkamel_sales_message_settings"
    const val PREF_ALTERNATE_NUMBERS = "alkamel_sales_alternate_numbers"
    const val PREF_ALTERNATE_NOTES_PREFIX = "alkamel_sales_notes_sim"
    const val PREF_STOCK_ALERTS = "alkamel_sales_stock_alerts"
    const val PREF_CATEGORY_PREFIXES_SIM1 = "alkamel_sales_prefixes_sim1"
    const val PREF_SALFNI_SETTINGS = "alkamel_sales_salfni_settings"
    const val PREF_COLLECT_WIN = "alkamel_sales_collect_win"
    const val PREF_UNAVAILABLE_CARD = "alkamel_sales_unavailable"
    const val PREF_CUSTOM_WALLET_SMS = "alkamel_sales_custom_wallets"
    const val PREF_SETTINGS = "alkamel_sales_settings"
    const val PREF_SMS_SENT_PARTS = "alkamel_sales_sms_parts"
    const val PREF_REWARD_SMS_PARTS = "alkamel_sales_reward_parts"
    const val PREF_UNAVAILABLE_SMS_PARTS = "alkamel_sales_unavailable_parts"
    const val PREF_WALLET_SMS_PARTS = "alkamel_sales_wallet_sms_parts"
    const val PREF_WALLET_CARD_LOCKS = "alkamel_sales_wallet_card_locks"
    const val PREF_SMS_ARCHIVE_SYNC = "alkamel_sales_archive_sync"
    const val PREF_SMS_ARCHIVE_STATUS = "alkamel_sales_archive_status"
    const val PREF_BACKGROUND_NOTICE = "alkamel_sales_bg_notice"
    const val PREF_CONTEST_SMS_PARTS = "alkamel_sales_contest_sms_parts"
    const val PREF_DELAYED_SMS_PARTS = "alkamel_sales_delayed_sms_parts"
    const val PREF_SALES_REPORT_PDF = "alkamel_sales_report_pdf"
    const val PREF_INBOX_RECONCILER = "alkamel_sales_inbox_reconciler"
    const val SALES_REPORTS_DIR = "alkamel_sales_reports"
}
