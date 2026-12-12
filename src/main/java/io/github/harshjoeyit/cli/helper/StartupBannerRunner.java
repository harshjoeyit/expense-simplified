package io.github.harshjoeyit.cli.helper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.PrintStream;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Component
@Order(-100)
@ConditionalOnProperty(name = "spring.shell.interactive.enabled", havingValue = "true", matchIfMissing = true)
public class StartupBannerRunner implements ApplicationRunner {

    static final List<String> STARTUP_TIPS = List.of(
            "Run 'import -f <file>' without '-i' to pick your account or card from a dropdown.",
            "During 'review', press [r] on any transaction to save an auto-categorization rule for future imports.",
            "During 'review', press [s] on any expense to split it with friends.",
            "Run 'email-account-add' to auto-fetch Swiggy, Amazon, and Flipkart item details from your inbox.",
            "Run 'settings' to customize currency symbol, export directory, or enrichment wait timeout.",
            "Run 'statements' to see your imported statements and their review or enrichment status.",
            "Run 'export' after reviewing to generate CSV files ready for your spreadsheet or Notion tracker.",
            "Run 'rules' to view, edit, or delete your saved auto-categorization rules."
    );

    private final OnboardingPromptHelper onboardingHelper;
    private final PrintStream out;

    @Autowired
    public StartupBannerRunner(OnboardingPromptHelper onboardingHelper) {
        this(onboardingHelper, System.out);
    }

    public StartupBannerRunner(OnboardingPromptHelper onboardingHelper, PrintStream out) {
        this.onboardingHelper = onboardingHelper;
        this.out = out;
    }

    @Override
    public void run(ApplicationArguments args) {
        printBanner();
    }

    public void printBanner() {
        out.println();
        out.println("╭─────────────────────────────────────────────────────╮");
        out.println("│  expense-simplified                                 │");
        out.println("│  Local-first expense tracking. Zero cloud clutter.  │");
        out.println("╰─────────────────────────────────────────────────────╯");
        if (!onboardingHelper.isOnboarded()) {
            out.println("👋  First time here? Run 'setup' to add your first bank account or card.");
        } else {
            onboardingHelper.getUserFirstName()
                    .ifPresent(name -> out.println("👋  Welcome back, " + name + "!"));
            String tip = STARTUP_TIPS.get(ThreadLocalRandom.current().nextInt(STARTUP_TIPS.size()));
            out.println("💡 Tip: " + tip);
        }
        out.println();
    }
}
