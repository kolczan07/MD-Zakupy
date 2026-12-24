# MD-Zakupy

Natywna aplikacja Android (Kotlin, Jetpack Compose) do zakupów w sklepie sklep-ecsystem.pl.

- wyszukiwarka i kategorie, ceny konta B2B po zalogowaniu
- galeria kafelków albo lista (ikona obok nagłówka wyników), jasny motyw
- strona produktu: zdjęcia, opis, specyfikacja, pliki do pobrania
- koszyk na telefonie, odświeżanie cen, własne pozycje (np. montaż)
- „Do koszyka” od razu ustawia tę samą ilość w koszyku na koncie w sklepie (można wyłączyć); innych produktów na koncie nie rusza
- PDF: oferta dla klienta z marżą, lista zakupów, zamówienie do EC System

APK buduje GitHub Actions po każdym pushu na `main` i publikuje w wydaniu `latest`.
Stały podpis wymaga sekretów `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (te same co w MD-Planer).
