# Model de negoci: anuncis i subscripció sense anuncis

Com es podria monetitzar League of Text: **anuncis amb AdMob** per a tothom i una **subscripció mensual de 0,99 €** per treure'ls. Tot el contingut (calendari, resultats, notificacions, draft, jugadors, gràfic d'or…) continua sent gratuït: l'únic que es paga és no veure anuncis.

> **Estat (5/12/2026):** només disseny. És l'última tasca del [full de ruta](FULL_DE_RUTA.md#monetització) i no es pot activar fins que es compleixin les [condicions prèvies](#condicions-prèvies).

## Condicions prèvies

Els anuncis són ús comercial. Abans de mostrar-ne cap de real cal:

1. **Llicència comercial de GRID.** Open Access és gratuït però **no comercial**. Els plans comercials tenen un preu a mida (sales@grid.gg). A canvi, desapareix el retard de 5 minuts de les dades en directe.
2. **Registre del producte al Developer Portal de Riot** amb l'estat *Approved* o *Acknowledged*. La política de Riot permet anuncis i subscripcions sempre que hi hagi un accés gratuït, la monetització no sigui abusiva i el producte no tingui **apostes ni joc d'atzar** (cap anunci ni afiliació de cases d'apostes).
3. **Avís de Riot** a l'app i a la fitxa de Google Play: «League of Text was created under Riot Games' "Legal Jibber Jabber" policy using assets owned by Riot Games. Riot Games does not endorse or sponsor this project.»

Mentre no es compleixin, el codi es pot fer i provar amb els **anuncis de prova de Google**, amb els reals desactivats.

## Anuncis (AdMob)

- **On:** un bàner adaptatiu fix a la part de baix de les llistes (Pròxims, En directe, Resultats, Seguint) i, com a molt, un anunci natiu cada N partits de la llista.
- **On no:** cap anunci a pantalla completa (intersticials), ni al detall d'un partit en directe a sobre del draft, la taula de jugadors o el gràfic d'or, ni a les notificacions push.
- **Consentiment (GDPR):** els usuaris són de la UE, així que cal el formulari de consentiment de Google (UMP SDK) abans de demanar cap anunci, i una opció al Perfil per tornar-lo a obrir. Sense consentiment, anuncis no personalitzats.
- **Interruptor:** una constant de compilació (`ADS_ENABLED`, `BuildConfig`) i els ids de les unitats d'anunci a `local.properties` o a variables de Gradle, **mai al repositori**, com la resta de claus. En compilacions de depuració, sempre els ids de prova de Google.

## Subscripció «Sense anuncis» (Google Play Billing)

| | |
|---|---|
| Producte | Subscripció de renovació automàtica `ad_free_monthly` |
| Preu | 0,99 €/mes (IVA inclòs) |
| Què dona | Cap anunci. Res més: el contingut és el mateix |
| Gestió | Des de Google Play (cancel·lar, canviar de mètode de pagament) |

### Quant es cobra

Amb el sistema de facturació de Google Play, a l'EEE la comissió d'una subscripció és un 10 % de servei més un 5 % de facturació, un 15 % en total.

| | Per subscripció i mes |
|---|---|
| Preu | 0,99 € |
| Sense IVA (21 %) | 0,82 € |
| Comissió de Google (15 %) | −0,12 € |
| **Net** | **≈ 0,70 €** |

Abans d'activar-la cal tornar a comprovar les comissions vigents a l'ajuda de Google Play Console.

### Comprovació de la subscripció

L'app no pot decidir sola si l'usuari és subscriptor: es podria falsejar.

1. **Compra (app):** Play Billing Library amb el `obfuscatedAccountId` = `uid` de Firebase quan hi ha compte. L'app envia el `purchaseToken` al backend.
2. **Verificació (backend):** una Lambda nova (`VerifySubscription`) consulta la Google Play Developer API (`purchases.subscriptionsv2.get`), **reconeix la compra** (si no, Google la reemborsa al cap de 3 dies) i desa a `Users/{uid}`:
   `adFree: { active, expiresAt, state, productId }`.
3. **Renovacions, cancel·lacions i impagaments:** les notificacions en temps real de Google Play (RTDN) arriben per Pub/Sub de Google Cloud a un endpoint HTTPS (una altra Lambda) que torna a consultar l'API i actualitza `adFree`. Estats a tenir en compte: període de gràcia (es manté sense anuncis), suspensió del compte (tornen els anuncis), cancel·lada però encara vigent fins a `expiresAt`.
4. **Regles de Firestore:** l'app **no** pot escriure `adFree`; només el backend (amb el compte de servei). Avui les regles només deixen escriure `subscribedMatches` i `updatedAt`, i ha de continuar així.
5. **Sense compte:** l'app consulta `queryPurchasesAsync()` en arrencar. La subscripció va lligada al compte de Google Play, de manera que es recupera després de reinstal·lar l'app o en un altre mòbil amb el mateix compte de Google.

La clau del compte de servei de la Play Developer API va a Secrets Manager, com la de Firebase i la de GRID.

### App

- **Perfil:** «Treu els anuncis — 0,99 €/mes», «Restaura la compra» i, si ja és subscriptor, l'estat i un enllaç a la gestió de subscripcions de Google Play.
- **Mentre es carrega l'estat** no es mostra cap anunci (millor perdre una impressió que mostrar-ne a qui paga).

## Fases

1. **Ara (TFG):** res a l'app. Aquest document com a proposta de model de negoci.
2. **Amb llicència comercial i registre a Riot:** AdMob amb consentiment, primer amb els anuncis de prova.
3. **Subscripció:** Play Billing, `VerifySubscription`, RTDN i regles de Firestore.
4. **Més endavant:** el mateix sistema de subscripció pot servir per a un pla «Pro» amb més funcions (seguir equips i competicions, estadístiques del torneig…) si mai té sentit.

## Riscos

- **Poca audiència:** amb pocs usuaris, AdMob dona molt poc. La subscripció només surt a compte si l'app té usuaris fidels durant les competicions.
- **Temporada:** fora de les lligues i de Worlds hi ha poca activitat; caldria esperar baixes de subscriptors entre temporades.
- **Cost de les dades:** la llicència comercial de GRID pot costar més del que generin els anuncis i les subscripcions. Cal saber-ne el preu abans de res.
