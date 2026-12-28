# Dati sintetici

`synthetic/` contiene esclusivamente dati **inventati** per test e prove: domini `.example.com`
(RFC 2606), partite IVA e telefoni fittizi. Non inserire mai dati reali di clienti.

`interpretazione/` contiene messaggi inventati e già anonimizzati, con gli esiti attesi. Li usa
`scripts/prova-modelli.sh` per confrontare i modelli:

- `flusso.json`: casi semplici, per una verifica veloce;
- `dataset.json`: 20 messaggi in stile PDF e vocale, per misurare la qualità.

Un campo `null` o assente deve essere vuoto. `descrizione` è la parte essenziale: quella letta può
essere più lunga, purché copiata dal messaggio.

Ogni file `.json` viene validato sintatticamente dalla CI (`jq empty`).
