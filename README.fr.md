<div align="center">

<img src=".github/assets/logo.svg" width="128" alt="Logo Short-Stoper" />

# Short-Stoper

**Gardez vos apps. Oubliez le scroll infini.**

Short-Stoper est une app Android gratuite qui ferme instantanément les YouTube Shorts, les Reels Instagram et Facebook, TikTok et Snapchat Spotlight, pour que vous puissiez continuer à utiliser le reste de chaque app.

[English](README.md) · **Français**

[![Dernière version](https://img.shields.io/github/v/release/MarinSillage/Short-Stoper?style=flat-square&color=8B5CF6&label=version)](https://github.com/MarinSillage/Short-Stoper/releases/latest)
[![Téléchargements](https://img.shields.io/github/downloads/MarinSillage/Short-Stoper/total?style=flat-square&color=22D3EE&label=t%C3%A9l%C3%A9chargements)](https://github.com/MarinSillage/Short-Stoper/releases)
[![Android 7.0+](https://img.shields.io/badge/Android-7.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white)](#-démarrage-rapide)
[![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?style=flat-square&logo=kotlin&logoColor=white)](app/src/main/java/com/shortstoper/app)
[![Aucun accès internet](https://img.shields.io/badge/acc%C3%A8s_internet-aucun-34D399?style=flat-square)](#-vie-privée)
[![Licence : MIT](https://img.shields.io/badge/licence-MIT-B8B4C9?style=flat-square)](LICENSE)
[![Étoiles](https://img.shields.io/github/stars/MarinSillage/Short-Stoper?style=flat-square&color=FACC15&label=%C3%A9toiles)](https://github.com/MarinSillage/Short-Stoper/stargazers)

<br />

<a href="https://github.com/MarinSillage/Short-Stoper/releases/latest/download/Short-Stoper.apk">
  <img src="https://img.shields.io/badge/T%C3%A9l%C3%A9charger_l'APK-8B5CF6?style=for-the-badge&logo=android&logoColor=white" alt="Télécharger l'APK" height="44" />
</a>

<br /><br />

<a href="https://marinsillage.github.io/Short-Stoper/"><img src=".github/assets/demo.gif" width="320" alt="Démo : Short-Stoper ferme les YouTube Shorts, les Reels Instagram et Snapchat Spotlight dès leur ouverture" /></a>

<sub><a href="https://marinsillage.github.io/Short-Stoper/">Démo complète et guide d’installation sur le site →</a></sub>

</div>

---

## 🤔 Pourquoi ?

Les fils de vidéos courtes sont conçus pour vous faire scroller sans fin. Supprimer YouTube ou Instagram, c'est aussi perdre les tutos, les messages et les amis. **Short-Stoper retire uniquement le fil infini** et laisse tout le reste fonctionner.

| | Short-Stoper | Minuteurs d'apps (Bien-être numérique…) | Désinstaller l'app |
|---|:---:|:---:|:---:|
| Bloque seulement Shorts / Reels / TikTok / Spotlight | ✅ | ❌ bloque toute l'app | ❌ bloque toute l'app |
| Garde les vidéos normales, DM et stories | ✅ | ⏳ jusqu'à la fin du minuteur | ❌ |
| Effet immédiat, pas de quota de temps à épuiser | ✅ | ❌ | ✅ |
| Instagram et TikTok s'ouvrent directement sur vos messages | ✅ | ❌ | ❌ |
| 100 % hors ligne, sans compte, sans pub | ✅ | ✅ | ✅ |
| Gratuit et open source | ✅ | ❌ | — |

## ✨ Fonctionnalités

- 🛑 **Blocage instantané** : YouTube Shorts, Reels Instagram (et la grille Explorer), Reels Facebook, vidéos TikTok et Snapchat Spotlight se ferment dès qu'ils s'ouvrent.
- 💬 **TikTok bascule sur les Messages** : le fil vidéo laisse place à votre boîte de réception, vos discussions et votre profil restent accessibles.
- 💬 **Instagram ouvre directement les Messages** : le fil d'accueil laisse place à vos DM.
- 🔒 **Privé par conception** : l'app n'a pas la permission d'accès à internet. Rien n'est enregistré, rien ne quitte votre téléphone.
- 🔔 **Auto-surveillance** : si Android désactive une autorisation indispensable (après une mise à jour ou un nettoyeur), une notification vous permet de la rétablir en un geste.
- 🔁 **Démarre avec le téléphone** : la protection reprend automatiquement après un redémarrage.
- 🪶 **Léger** : Kotlin natif, aucune bibliothèque d'interface tierce, build release minifié.

## 🚀 Démarrage rapide

1. **[Téléchargez le dernier APK](https://github.com/MarinSillage/Short-Stoper/releases/latest)** et installez-le.
2. Ouvrez **Paramètres › Applications › Short-Stoper › ⋮ › Autoriser les paramètres restreints**.
3. Ouvrez Short-Stoper et activez le **service d'accessibilité**.
4. Réglez la **Batterie** sur **Non restreinte** pour qu'Android ne coupe pas le bloqueur en arrière-plan.

C'est tout. Ouvrez un Short pour le voir se fermer.

<details>
<summary><b>Pourquoi « Autoriser les paramètres restreints » ?</b></summary>

<br />

Depuis Android 13, l'interrupteur d'accessibilité est masqué pour les apps installées hors du Play Store. C'est une sécurité, pas une erreur. L'étape 2 le débloque pour Short-Stoper uniquement. Si le menu ⋮ n'apparaît pas, essayez d'abord une fois d'activer l'accessibilité : le menu apparaît ensuite.

</details>

<details>
<summary><b>Le bloqueur s'arrête au bout d'un moment</b></summary>

<br />

C'est presque toujours l'optimisation de batterie. Réglez **Paramètres › Applications › Short-Stoper › Batterie** sur **Non restreinte**. Sur Xiaomi, Huawei, Oppo et téléphones similaires, activez aussi le **Démarrage automatique** (l'app a un bouton pour ça). Short-Stoper envoie une notification dès qu'un de ces réglages est désactivé.

</details>

## ⚙️ Comment ça marche

```mermaid
flowchart LR
    A[L'écran change dans<br/>YouTube / Instagram / Facebook<br/>TikTok / Snapchat] --> B{Écran de vidéos<br/>courtes détecté ?}
    B -- Non --> C[Ne rien faire]
    B -- Oui --> D[Appuyer sur Retour]
    D --> E{Toujours sur le fil ?}
    E -- Oui, après 3 essais --> F[Aller à l'écran d'accueil]
    E -- Non --> G[✅ Vous êtes revenu où vous étiez]
```

Short-Stoper utilise le **service d'accessibilité** d'Android pour lire la *structure* de l'écran (identifiants d'interface, types d'éléments, onglet sélectionné), pas son contenu. Chaque app a son propre détecteur :

| App | Ce qui est bloqué | Détecteur |
|---|---|---|
| YouTube | Lecteur Shorts | [`YouTubeShortsDetector.kt`](app/src/main/java/com/shortstoper/app/detection/YouTubeShortsDetector.kt) |
| Instagram | Onglet Reels · Reels plein écran · grille Explorer · Accueil → Messages | [`InstagramReelsDetector.kt`](app/src/main/java/com/shortstoper/app/detection/InstagramReelsDetector.kt) |
| Snapchat | Spotlight · vidéos publiques de Découvrir | [`SnapchatSpotlightDetector.kt`](app/src/main/java/com/shortstoper/app/detection/SnapchatSpotlightDetector.kt) |
| TikTok | Fils Pour toi / Abonnements / Amis · toute vidéo → Messages | [`TikTokDetector.kt`](app/src/main/java/com/shortstoper/app/detection/TikTokDetector.kt) |
| Facebook | Onglet Reels · Reels plein écran | [`FacebookReelsDetector.kt`](app/src/main/java/com/shortstoper/app/detection/FacebookReelsDetector.kt) |

<details>
<summary><b>Instagram : que se passe-t-il exactement sur l'Accueil ?</b></summary>

<br />

Dès que le fil d'accueil Instagram s'affiche (au lancement ou en appuyant sur Accueil), Short-Stoper ouvre **Messages**. Il réessaie tant que le fil reste à l'écran, même pendant que vous scrollez. Si Instagram ignore les clics d'accessibilité, l'app envoie un tap direct sur l'onglet Messages. Seuls les onglets de navigation Accueil et Messages sont vérifiés ; le contenu des messages n'est jamais lu. Les Reels plein écran restent bloqués.

</details>

## 🔒 Vie privée

- **Aucune permission `INTERNET`** dans le [manifeste](app/src/main/AndroidManifest.xml) : l'app ne peut physiquement rien envoyer.
- Pas de compte, pas de statistiques, pas de pub.
- Les informations d'écran sont traitées en temps réel, sur l'appareil, et jamais enregistrées.
- Tout le code source est ici : vous pouvez le vérifier vous-même.

## 🛠️ Compiler depuis les sources

```bash
git clone https://github.com/MarinSillage/Short-Stoper.git
cd Short-Stoper
./gradlew assembleDebug   # APK dans app/build/outputs/apk/debug/
```

Nécessite le JDK 17 et le SDK Android (ou ouvrez simplement le dossier dans Android Studio).

## 🤝 Contribuer

Shorts, Reels, TikTok et Spotlight changent régulièrement d'interface, et un détecteur peut casser après une mise à jour. Toute aide est la bienvenue :

- 🐛 **Quelque chose n'est plus bloqué ?** [Ouvrez une issue](https://github.com/MarinSillage/Short-Stoper/issues/new) en précisant l'app, sa version et votre modèle de téléphone.
- 💡 **Envie qu'une autre app soit prise en charge** (Pinterest, clips Twitch, vidéos LinkedIn…) ? Ouvrez une issue pour en discuter.
- 🔧 **Les pull requests** sont bienvenues : chaque app a son petit détecteur dans [`detection/`](app/src/main/java/com/shortstoper/app/detection).

Si Short-Stoper vous a rendu du temps, **une ⭐ aide d'autres personnes à le trouver.**

## 📄 Licence

[MIT](LICENSE) : libre d'utiliser, de modifier et de partager.

## 📈 Historique des étoiles

<a href="https://star-history.com/#MarinSillage/Short-Stoper&Date">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="https://api.star-history.com/svg?repos=MarinSillage/Short-Stoper&type=Date&theme=dark" />
    <source media="(prefers-color-scheme: light)" srcset="https://api.star-history.com/svg?repos=MarinSillage/Short-Stoper&type=Date" />
    <img src="https://api.star-history.com/svg?repos=MarinSillage/Short-Stoper&type=Date" alt="Graphique de l'historique des étoiles" width="600" />
  </picture>
</a>
