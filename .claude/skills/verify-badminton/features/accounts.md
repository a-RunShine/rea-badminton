# Accounts and login forms

The 账号 tab lets a user see saved accounts, add one account through the 添加账号 form, or paste multiple `学号 密码` lines in 批量登录. On a fresh install it shows the empty state and the two creation entries; the forms validate/summarise input locally before opening the school login WebView.

## Sub-features

- `accounts-empty` shows `还没有账号`, `0 个`, the 添加账号 and 批量登录 entries, and the account safety note on a fresh install.
- `account-add-validation` opens 添加账号, rejects a student id shorter than 6 digits with `学号是 6 到 20 位数字`, and keeps 开始登录 unavailable until the id and password are valid.
- `account-batch-parse` opens 批量登录, masks pasted passwords, and previews recognised rows (`第 1 行 · 学号 0101`) and the enabled count `开始登录（1 个）`.
- `account-login` opens the visible school login WebView from 添加账号 or 批量登录 and saves the account after real CAS login (requires real credentials and campus network).
- `accounts-list` lists saved accounts with the `可下单` switch, rename/delete long-press actions, and the `添加账号`/`批量登录` entries (requires at least one saved account).

## How to get to it (user POV)

- Open the 账号 tab from the bottom tab bar (`账号`), the home account card, or the home `添加账号` text.
- Tap `添加账号` in the empty state or below the account list to open the form with fields `名字（可不填）`, `学号`, `密码` and the `开始登录` button.
- Tap `批量登录` to open the multi-line paste screen with `每行一个账号，学号和密码用空格或逗号隔开` and the `开始登录（N 个）` button.
- Tap `开始登录` to enter the school login WebView; saved accounts appear back in the list with a per-account `可下单` switch and a long-press `改名`/`删除账号` menu.

## Driving it with control-badminton

Preconditions:

- Fresh `control-badminton launch` + `doctor: OK`; no account has been saved yet.
- The app is on the 值守 home screen.

- **Open empty accounts.** Tap the bottom tab. Run `control-badminton tap --desc "账号"`, `control-badminton wait --text "还没有账号"`, `control-badminton wait --text "0 个"`, `control-badminton save-ui --name accounts/01-empty.xml`, and `control-badminton screenshot --name accounts/01-empty.png`. The hierarchy shows `添加账号`, `批量登录`, the empty card, and the four tab labels.
- **Add-account validation.** Open the form and enter an invalid id. Run `control-badminton tap --text "添加账号"`, `control-badminton wait --text "开始登录"`, `control-badminton tap --text "1000000106"`, `control-badminton type --text "123"`, and `control-badminton wait --text "学号是 6 到 20 位数字"`. Capture `control-badminton save-ui --name accounts/02-add-invalid.xml` and `control-badminton screenshot --name accounts/02-add-invalid.png`; the field shows `123`, the inline error is visible, and the placeholders `比如 阿凯`/`学校登录密码` remain untouched. Return with `control-badminton tap --desc "返回"` and `control-badminton wait --text "还没有账号"`.
- **Batch-paste parse.** Open batch login, focus the paste field, and type one synthetic line with a space. Run `control-badminton tap --text "批量登录"`, `control-badminton wait --text "每行一个账号，学号和密码用空格或逗号隔开"`, `control-badminton tap --contains "1000000101 密码"`, `control-badminton type --text "1000000101 pwd"`, `control-badminton wait --contains "第 1 行 · 学号 0101"`, and `control-badminton wait --text "开始登录（1 个）"`. Capture `control-badminton save-ui --name accounts/03-batch-parsed.xml` and `control-badminton screenshot --name accounts/03-batch-parsed.png`; the text field masks the password as bullets while the preview shows the last four student-id digits. Return with `control-badminton tap --desc "返回"` and `control-badminton wait --text "还没有账号"`.
- **Real account login (credential-gated).** With a real 6–20 digit student id and password, fill `学号` and `密码` through the placeholders `1000000106` and `学校登录密码`, tap `开始登录`, and complete the school CAS page (including any captcha) in the WebView. Observable end state: the login screen closes with a success notice and the 账号 tab lists the account with `可下单`. On the offline verification emulator this precondition is missing; record this entry as unverified rather than substituting fake tokens.
- **Saved-account management (requires saved account).** From the account list, toggle the per-account switch (`contentDescription` is `<账号名> 可下单`) to exclude/include it from ordering, and open the row menu with `control-badminton longpress --text "<账号显示名>"` (use `--contains` if the label is dynamic; the helper holds the node center 800 ms via `input swipe x y x y 800`) for the `改名` / `删除账号` actions. Observable end state: the header count `可下单 N / M` or the list updates, and after deletion the row and its local credentials are gone. This path needs a saved account and is not reachable on a fresh offline emulator.
- **Proof.** Artifacts `accounts/01-empty.*`, `02-add-invalid.*`, `03-batch-parsed.*` under `evidence/<run_id>/accounts/` show the user action and resulting state; they must survive `control-badminton cleanup`.

## Gotchas

- The 批量登录 placeholder is a single node containing line breaks (`1000000101 密码\n1000000102,密码\n# 这一行是说明`), so `tap --text "1000000101 密码"` fails. Target it with `tap --contains "1000000101 密码"`.
- The add form's labels (`学号`, `密码`) are plain text above `BasicTextField`s; tap the placeholder text (`1000000106`, `学校登录密码`) or the entered text to focus the field before `type`.
- `type` does not drive a Chinese IME. Keep test input ASCII/digits; synthetic ids must use the documented demo shape (`1000000xxx`), never real student credentials, passwords, or tokens.
- Batch paste masks passwords in the display but keeps the real text for parsing; proof should show the preview row and count, not the raw password.
- `开始登录` opens a real WebView to the school CAS/auth server; without network and a real account the form cannot complete. Do not write fake tokens into DataStore or Room to pass this journey.
- The header shows `0 个` only in the empty state; once accounts exist it switches to `可下单 N / M`, so empty-state assertions must start from a fresh install.
