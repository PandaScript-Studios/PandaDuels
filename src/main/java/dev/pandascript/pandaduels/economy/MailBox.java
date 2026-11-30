package dev.pandascript.pandaduels.economy;

import dev.pandascript.pandaduels.config.Messages;
import dev.pandascript.pandaduels.storage.Storage;
import dev.pandascript.pandaduels.util.ItemCodec;
import dev.pandascript.pandaduels.util.Sched;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Items owed to a player (stake winnings). Given only into free slots; what doesn't fit stays in the mail. */
public final class MailBox {

    private final Storage storage;
    private final Sched sched;
    private final Messages msg;

    public MailBox(Storage storage, Sched sched, Messages msg) {
        this.storage = storage;
        this.sched = sched;
        this.msg = msg;
    }

    public void notifyIfAny(Player p) {
        storage.mail(p.getUniqueId()).thenAccept(list -> {
            if (!list.isEmpty()) {
                sched.entity(p, () -> msg.send(p, "mail-waiting"));
            }
        });
    }

    /**
     * Takes the mail out of storage first (one step, so a second claim finds nothing), then gives what fits.
     * What doesn't fit, or everything if the player left in between, goes back in as new mail.
     */
    public void claim(Player p) {
        storage.takeMail(p.getUniqueId()).thenAccept(list -> {
            if (list.isEmpty()) {
                sched.entity(p, () -> msg.send(p, "mail-none"));
                return;
            }
            sched.entity(p, () -> {
                List<ItemStack> keep = new ArrayList<>();
                for (Storage.Mail m : list) {
                    for (ItemStack it : ItemCodec.decode(m.items(), 0)) {
                        if (it != null && !it.getType().isAir()) {
                            keep.addAll(p.getInventory().addItem(it).values());
                        }
                    }
                }
                if (!keep.isEmpty()) {
                    storage.addMail(p.getUniqueId(), ItemCodec.encode(keep.toArray(new ItemStack[0])), list.get(0).reason());
                }
                msg.send(p, "mail-claimed", "left", keep.isEmpty() ? "Everything is in your inventory."
                        : keep.size() + " stacks didn't fit; make room and claim again.");
            }, () -> {
                for (Storage.Mail m : list) {
                    storage.addMail(m.uuid(), m.items(), m.reason());
                }
            });
        });
    }

}
