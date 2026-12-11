package io.github.harshjoeyit.cli.helper;

import io.github.harshjoeyit.core.model.NormalizedTransaction;
import io.github.harshjoeyit.core.model.TxnDirection;
import io.github.harshjoeyit.split.InvalidSplitException;
import io.github.harshjoeyit.split.model.*;
import io.github.harshjoeyit.split.service.FriendService;
import io.github.harshjoeyit.split.service.SplitService;
import lombok.extern.slf4j.Slf4j;
import org.jline.terminal.Terminal;
import org.springframework.core.io.ResourceLoader;
import org.springframework.shell.component.support.SelectorItem;
import org.springframework.shell.style.TemplateExecutor;
import org.springframework.stereotype.Component;

import java.io.PrintWriter;
import java.util.*;
import java.util.function.Function;

import static java.util.stream.Collectors.toMap;

@Slf4j
@Component
public class SplitPromptHelper {

    private final SplitService splitService;
    private final FriendService friendService;
    private final TerminalPromptHelper promptHelper;
    private final OnboardingPromptHelper onboardingHelper;

    public SplitPromptHelper(
            SplitService splitService,
            FriendService friendService,
            TerminalPromptHelper promptHelper,
            OnboardingPromptHelper onboardingHelper
    ) {
        this.splitService = splitService;
        this.friendService = friendService;
        this.promptHelper = promptHelper;
        this.onboardingHelper = onboardingHelper;
    }

    public boolean promptSplit(
            NormalizedTransaction txn,
            Terminal terminal,
            ResourceLoader resourceLoader,
            TemplateExecutor templateExecutor) {

        PrintWriter writer = terminal.writer();
        if (txn.getDirection() == TxnDirection.CREDIT) {
            writer.println("⚠ Cannot split income/credit transaction");
            terminal.flush();
            return false;
        }

        List<Friend> friends = friendService.getAllFriends();

        if (friends.isEmpty()
                && onboardingHelper != null
                && onboardingHelper.promptYesNo(
                        "No friends configured. Add a friend now?", true,
                        terminal, resourceLoader, templateExecutor)
        ) {
            onboardingHelper.promptAndAddFriend(terminal, resourceLoader, templateExecutor);
            friends = friendService.getAllFriends();
        }

        if (friends.isEmpty()) {
            writer.println("⚠ No friends configured. Add friends using 'friend-add' command");
            terminal.flush();
            return false;
        }

        // Select participants
        List<SelectorItem<Friend>> friendOptions = new ArrayList<>();
        friendOptions.add(SelectorItem.of("Myself", Friend.SELF, true, true));
        for (Friend friend : friends) {
            friendOptions.add(SelectorItem.of(friend.name(), friend));
        }

        List<Friend> selectedFriends = promptHelper.promptSelectMultiItems(
                "Split with (space to toggle): ", friendOptions, terminal, resourceLoader, templateExecutor);
        boolean hasFriendOtherThanSelf = selectedFriends.stream().anyMatch(f -> !f.isSelf());
        if (!hasFriendOtherThanSelf) {
            writer.println("⚠ Need to select at least one friend (other than self) to split");
            terminal.flush();
            return false;
        }

        if (selectedFriends.size() == 1 && selectedFriends.get(0).equals(Friend.SELF)) {
            writer.println("⚠ Need to select at least one friend to split");
            terminal.flush();
            return false;
        }
        Map<Friend, Double> valuePerFriend =
                selectedFriends.stream().collect(toMap(Function.identity(), k -> 0.0));

        // Select strategy
        List<SelectorItem<SplitStrategy>> splitStrategyOptions = new ArrayList<>();
        for (SplitStrategy strategy : SplitStrategy.values()) {
            splitStrategyOptions.add(SelectorItem.of(strategy.name(), strategy));
        }

        Optional<SplitStrategy> optnSelectedSplitStrategy =
                promptHelper.promptSelectSingleItem("Split By:", splitStrategyOptions, 5, terminal, resourceLoader, templateExecutor);
        if (optnSelectedSplitStrategy.isEmpty()) {
            writer.println("Split cancelled");
            terminal.flush();
            return false;
        }

        SplitStrategy selectedSplitStrategy = optnSelectedSplitStrategy.get();

        // If strategy is not EQUAL, prompt amount/share/percent for each friend
        if (!selectedSplitStrategy.equals(SplitStrategy.EQUAL)) {
            double remaining = selectedSplitStrategy == SplitStrategy.PERCENT
                    ? 100.0
                    : txn.getAmount();

            for (Friend friend : selectedFriends) {
                String unit = switch (selectedSplitStrategy) {
                    case PERCENT -> " (%)";
                    case SHARE -> " (shares)";
                    case CUSTOM -> " (₹)";
                    default -> "";
                };

                String defaultValue;
                if (selectedSplitStrategy == SplitStrategy.SHARE) {
                    defaultValue = "1";
                } else {
                    double rem = Math.max(0.0, remaining);
                    defaultValue = (rem % 1 == 0)
                            ? String.format(Locale.ROOT, "%.0f", rem)
                            : String.format(Locale.ROOT, "%.2f", rem);
                }

                Optional<String> optnValue = promptHelper.promptString(
                        friend.name() + unit + ":", defaultValue, terminal, resourceLoader, templateExecutor);
                if (optnValue.isPresent()) {
                    try {
                        double value = Double.parseDouble(optnValue.get().trim());
                        valuePerFriend.put(friend, value);
                        remaining -= value;
                    } catch (NumberFormatException e) {
                        writer.println("⚠ Invalid number: " + optnValue.get());
                        terminal.flush();
                        return false;
                    }
                }
            }
        }

        // Save split
        SplitInput splitInput = SplitInput.builder()
                .amount(txn.getAmount())
                .strategy(selectedSplitStrategy)
                .valuePerFriend(valuePerFriend)
                .build();

        try {
            SplitResult splitResult = splitService.split(txn.getId(), splitInput);
            writer.println(String.format("%n✓ Split saved successfully!"));
            writer.println(String.format("  • Your share: ₹%.2f", splitResult.myShare()));
            for (TransactionSplit split : splitResult.splits()) {
                writer.println(String.format("  • %s owes: ₹%.2f", split.friendName(), split.amount()));
            }
            return true;
        } catch (InvalidSplitException e) {
            writer.println("⚠ Split failed: " + e.getMessage());
            return false;
        } catch (Exception e) {
            writer.println("⚠ Unexpected error while splitting: " + e.getMessage());
            log.error("Failed to split transaction {}", txn.getId(), e);
            return false;
        } finally {
            terminal.flush();
        }
    }
}
