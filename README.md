# Wantok Savings v1.1

Offline-first group savings ledger for wantok, church, women's and market savings groups. Kotlin, Jetpack Compose, Room. English + Tok Pisin. Currency fixed to PGK.

## Features
- Contributions, loans (interest, due date), repayments, expenses, payouts
- Rotating payouts: set the order or shuffle, see the schedule, record the payout
- Reminders: daily local notification before each contribution day; SMS/WhatsApp buttons to remind unpaid members
- Bluetooth sync: admin phones host, other phones sync over Bluetooth with no internet
- Roles: Admin (edit) and Member (view only); admin code protects admin sync
- Ledger with soft-delete and changes log, shareable report, PIN lock

## Bluetooth sync, step by step
1. Pair the phones once in Android Bluetooth settings.
2. Admin phone: Sync > Start hosting (keep the screen open).
3. Other phone: Sync (or "Join a group" on a fresh install) > tap the admin phone.

## Build
Push to GitHub; Actions builds the debug APK (Artifacts). Or open in Android Studio.
