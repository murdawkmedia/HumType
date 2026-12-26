package com.murdawkmedia.humtype.core;

import java.util.Locale;

/** Exact package matches only. Never inspect a title, URL or editor contents for style. */
public final class AppStyleClassifier {
  private AppStyleClassifier() {}

  public static AppCategory classify(String packageName) {
    if (packageName == null) return AppCategory.OTHER;
    return switch (packageName.toLowerCase(Locale.ROOT)) {
      case "com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms",
          "com.google.android.apps.messaging", "org.telegram.messenger", "com.facebook.orca",
          "com.android.mms", "com.android.messaging", "com.samsung.android.messaging"
          -> AppCategory.PERSONAL_MESSAGE;
      case "com.slack", "com.microsoft.teams", "com.discord", "com.mattermost.rn",
          "com.mattermost.oxide", "com.zulipmobile", "com.zulip.flutter"
          -> AppCategory.WORK_MESSAGE;
      case "com.google.android.gm", "ch.protonmail.android", "com.microsoft.office.outlook",
          "com.fsck.k9", "net.thunderbird.android", "com.fastmail.app" -> AppCategory.EMAIL;
      case "com.termux", "com.foxdebug.acode", "com.foxdebug.acodefree", "com.github.android"
          -> AppCategory.CODE;
      case "com.x8bit.bitwarden", "com.onepassword.android", "com.agilebits.onepassword",
          "com.kunzisoft.keepass.free", "com.kunzisoft.keepass.pro", "com.kunzisoft.keepass.libre",
          "com.android.keepass", "com.lastpass.lpandroid", "com.dashlane", "proton.android.pass",
          "com.google.android.apps.authenticator2", "com.beemdevelopment.aegis", "com.authy.authy",
          "com.azure.authenticator", "com.duosecurity.duomobile", "com.bitwarden.authenticator",
          "com.chase.sig.android", "com.infonow.bofa", "com.wf.wellsfargomobile",
          "com.konylabs.capitalone", "com.td", "com.tdbank", "com.rbc.mobile.android",
          "com.scotiabank.banking", "com.bmo.mobile", "com.cibc.android.mobi",
          "com.wealthsimple.trade", "com.wealthsimple", "com.coinbase.android",
          "org.toshi", "com.squareup.cash", "com.venmo", "com.paypal.android.p2pmobile",
          "com.revolut.revolut", "com.transferwise.android", "com.google.android.apps.walletnfcrel"
          -> AppCategory.SENSITIVE;
      default -> AppCategory.OTHER;
    };
  }
}
