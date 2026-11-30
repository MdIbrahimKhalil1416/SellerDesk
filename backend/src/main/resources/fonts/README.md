# Bundled fonts (invoice and packing slip PDFs)

Used by `com.sellerdesk.invoice.service.InvoiceFonts` (docs/modules/INVOICE.md §4). Embedded as
subsets in every generated PDF, so no fonts need to be installed on the server or the reader's
device.

| File | Family / version | Source | SHA-256 |
|------|------------------|--------|---------|
| `NotoSansBengali-Regular.ttf` | Noto Sans Bengali 3.011 (hinted, static) | https://github.com/notofonts/notofonts.github.io/tree/main/fonts/NotoSansBengali/hinted/ttf | `b55c62ee531e3214da6c0701daecea89a52ba42db7d8206b92e6b51f397a3193` |
| `NotoSansBengali-Bold.ttf` | Noto Sans Bengali 3.011 (hinted, static) | same | `923c6a4c2eb618a57ed83f4bca855b4f5287b87906a4d9df40a2ffa8ebd8c2e8` |
| `NotoSans-Regular.ttf` | Noto Sans 2.015 (hinted, static) | https://github.com/notofonts/notofonts.github.io/tree/main/fonts/NotoSans/hinted/ttf | `478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823` |
| `NotoSans-Bold.ttf` | Noto Sans 2.015 (hinted, static) | same | `1df075a380fc7cb898acf64c1f7b3b4dd780de3caa860178bf929de35817a913` |

**Licence:** SIL Open Font License 1.1, see `OFL.txt` (it must stay next to the fonts). Bundling
and embedding are allowed; the fonts must not be sold on their own, and must not be modified
(a modified font would have to be renamed).

**Updating:** download the new files from the same place, replace them, update the table
(`sha256sum *.ttf`), and check the Bangla sample in `OrderPdfRendererTest` still renders
correctly (docs/modules/INVOICE.md §10.3).
