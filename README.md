# Proof of Concept – 13oolean

Proof of Concept realizzato dal gruppo **13oolean** per il progetto didattico
del corso di Ingegneria del Software (Università degli Studi di Padova, A.A. 2026/2027).

> [!WARNING]
> Questo repository ha il solo scopo di verificare la validità delle scelte
> tecnologiche. Il codice **non verrà riutilizzato** nel MVP e il repository
> verrà archiviato dopo la revisione RTB.

## Obiettivi

Il PoC verifica la fattibilità di ciascun modulo del sistema:

| Modulo | Cosa verifichiamo | Tecnologia | Esito |
|---|---|---|---|
| [Acquisizione](acquisizione/) | Da definire | Da definire | ⏳ |
| [Estrazione](estrazione/) | Da definire | Da definire | ⏳ |
| [Interpretazione (LLM)](interpretazione/) | Da definire | Da definire | ⏳ |
| [Integrazione B2B](integrazione-b2b/) | Da definire | Da definire | ⏳ |

Legenda esito: ⏳ in corso · ✅ verificato · ❌ scartato

## Struttura del repository

- `acquisizione/`, `estrazione/`, `interpretazione/`, `integrazione-b2b/`: un modulo per cartella, ciascuno con il proprio README
- `docs/`: esiti delle verifiche e motivazioni delle scelte tecnologiche
- `.github/`: pipeline di integrazione continua e modelli per issue e Pull Request

## Requisiti e avvio

_Da completare una volta definito lo stack tecnologico._

Le variabili d'ambiente necessarie sono elencate in [`.env.example`](.env.example):
copiarlo in un file `.env` e compilarlo con i propri valori. Il file `.env` non va mai committato.

## Come contribuire

_Da completare con la definizione del workflow di sviluppo (branch, Pull Request, convenzioni)._

## Documentazione

La documentazione di progetto si trova nel repository
[Documentazione](https://github.com/Team-13oolean/Documentazione).

## Team

- Andrea Guerra
- Davide Menegaldo
- Francesco Cirigliano
- Gabriele Maria D'Amico
- Giacomo Lazzarotto
- Michele Tosato
