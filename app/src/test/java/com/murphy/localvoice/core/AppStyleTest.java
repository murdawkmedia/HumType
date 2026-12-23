package com.murphy.localvoice.core;

import java.util.Map;
import static com.murphy.localvoice.core.AppCategory.*;
import static com.murphy.localvoice.core.AppStyleMode.*;

public final class AppStyleTest {
  private static int checks;
  private static final TextPostProcessor.Options OPTIONS = new TextPostProcessor.Options(
      CleanupLevel.LIGHT, true, true, false,
      new PersonalDictionary(Map.of("voice app", "Local Voice", "suffix", "Company."),
          Map.of("sign off", "See you there.")));

  public static void main(String[] args) {
    packages(PERSONAL_MESSAGE, "com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms",
        "com.google.android.apps.messaging", "org.telegram.messenger", "com.facebook.orca",
        "com.android.mms", "com.android.messaging");
    packages(WORK_MESSAGE, "com.Slack", "com.microsoft.teams", "com.discord", "com.mattermost.rn",
        "com.zulipmobile", "com.zulip.flutter");
    packages(EMAIL, "com.google.android.gm", "ch.protonmail.android", "com.microsoft.office.outlook",
        "com.fsck.k9", "net.thunderbird.android", "com.fastmail.app");
    packages(CODE, "com.termux", "com.foxdebug.acode", "com.foxdebug.acodefree", "com.github.android");
    packages(SENSITIVE, "com.x8bit.bitwarden", "com.onepassword.android", "com.kunzisoft.keepass.free",
        "com.google.android.apps.authenticator2", "com.beemdevelopment.aegis", "com.authy.authy",
        "com.chase.sig.android", "com.infonow.bofa", "com.wf.wellsfargomobile", "com.konylabs.capitalone",
        "com.td", "com.rbc.mobile.android", "com.scotiabank.banking", "com.bmo.mobile",
        "com.cibc.android.mobi", "com.wealthsimple.trade", "com.coinbase.android", "com.squareup.cash",
        "com.venmo", "com.paypal.android.p2pmobile");
    packages(OTHER, null, "", "example.com.termux", "com.whatsapp.fake");
    DestinationGuard guard = new DestinationGuard();
    guard.bind(snapshot("com.Slack"));
    guard.observe(snapshot("com.google.android.gm"));
    check(WORK_MESSAGE, guard.target().category);
    check(false, DestinationGuard.eligible(snapshot("com.x8bit.bitwarden")));
    style("Hello.", PERSONAL_MESSAGE, AUTO, "Hello");
    style("Hello.", WORK_MESSAGE, AUTO, "Hello");
    style("Hello.", EMAIL, AUTO, "Hello.");
    style("Hello.", OTHER, AUTO, "Hello.");
    style("Hello.", EMAIL, CASUAL, "Hello");
    style("Hello.", PERSONAL_MESSAGE, FORMAL, "Hello.");
    for (String s : new String[]{"Hello!", "Hello?", "Wait...", "One. Two.", "Really? Yes.", "“Really?” Yes.",
        "Meet Dr.", "In the U.S.", "https://example.org.", "mail@example.org."})
      style(s, PERSONAL_MESSAGE, AUTO, s);
    style("voice app period", WORK_MESSAGE, AUTO, "Local Voice");
    style("suffix", PERSONAL_MESSAGE, AUTO, "Company.");
    style("Sign off.", PERSONAL_MESSAGE, AUTO, "See you there.");
    for (AppStyleMode mode : AppStyleMode.values())
      style("Um, voice app new line five bucks.", CODE, mode, "Um, Local Voice new line five bucks.");
    style("voice app new line\nperiod", PERSONAL_MESSAGE, RAW, "Local Voice new line period");
    style("voice app.", SENSITIVE, CASUAL, "voice app.");
    System.out.println("App styles: " + checks + " passed");
  }

  private static DestinationGuard.Snapshot snapshot(String pkg) {
    return new DestinationGuard.Snapshot(pkg, 1, "editor", 1, "a".repeat(64), 0, 0, false, false, true);
  }
  private static void packages(AppCategory expected, String... names) {
    for (String name : names) check(expected, AppStyleClassifier.classify(name));
  }
  private static void style(String raw, AppCategory category, AppStyleMode mode, String expected) {
    check(expected, AppStyleApplier.process(raw, OPTIONS, category, mode).text());
  }
  private static void check(Object expected, Object actual) {
    if (!expected.equals(actual)) throw new AssertionError(expected + " != " + actual);
    checks++;
  }
}
