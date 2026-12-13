<!-- Titolo della PR nel formato Conventional Commits, es. "feat(extraction): estrazione testo da PDF con PDFBox".
     Con lo squash merge il titolo diventa il messaggio del commit su main. -->

## Descrizione della modifica

<!-- Cosa cambia e perché. -->

## Issue collegata

<!-- Il numero dopo "Closes #" chiude automaticamente la issue al merge. -->
Closes #

## Checklist

- [ ] Il codice rispetta il package `io.app` e compila senza errori (`./mvnw verify`).
- [ ] Sono stati aggiunti o aggiornati i test automatici.
- [ ] Nel diff non ci sono segreti, password o dati reali di clienti (`bash scripts/verify_no_secrets.sh`).
- [ ] Se la PR conclude una verifica, è aggiornato `docs/moduli/<modulo>.md` (ed eventualmente una decisione in `docs/decisioni/`).
- [ ] Gli eventuali bug corretti sono annotati in `docs/REGISTRO_BUG_RISOLTI.md`.
