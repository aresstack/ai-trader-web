package demo.ui.fx.settings;

import demo.ui.fx.assistant.ModelSettings;
import demo.ui.fx.setup.access.ModelAccess;
import demo.ui.fx.ui.SearchableChoice;
import javafx.application.Platform;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * The advisors' two language models: a fast one that leads the conversation and a large one for thorough work, chosen
 * from what their service offers. The names are asked for in the background, what was chosen before stands there at
 * once. The models marked with the star stand first; until a star was clicked these are the recommended ones.
 */
final class ModelRows {
    /**
     * What came of asking the service.
     *
     * @param key     whether the entry in KeePass holds a key
     * @param problem why there is no list, in words for the user; empty when there is one
     */
    record Answer(boolean key, String problem) {
    }

    private static final double WIDTH = 360;
    private static final String WAITING = "Zuerst braucht der Dienst seinen Schlüssel, dann stehen hier die Modelle.";

    private final ModelSettings settings;
    private final ModelAccess.Services services;
    private final Executor worker;
    private final SearchableChoice talk = new SearchableChoice("Modell suchen");
    private final SearchableChoice work = new SearchableChoice("Modell suchen");
    /** Stand around the choices, because a disabled one shows no tooltip. */
    private final HBox talkPlace = place(talk), workPlace = place(work);
    private final Tooltip waiting = new Tooltip(WAITING);
    /** What was stored when the rows were filled last. */
    private ModelSettings.Choice stored;
    /** Counts the questions; the answer to an earlier one is dropped. */
    private int asked;

    ModelRows(AdvisorChoices advisors, Executor worker) {
        settings = advisors.models();
        services = advisors.services();
        this.worker = worker;
        stored = settings.get();
        talk.setId("model-name");
        talk.setText(stored.model());
        work.setId("model-work-name");
        work.setText(stored.workModel());
        List<String> favourites = settings.favourites();
        for (SearchableChoice list : List.of(talk, work)) {
            list.setNothing("Die Modelle werden geladen …");
            list.setFavourites(favourites);
            list.enableFavourites(this::mark);
        }
    }

    private static HBox place(SearchableChoice choice) {
        HBox.setHgrow(choice, Priority.ALWAYS);
        HBox place = new HBox(choice);
        place.setMinWidth(80);
        place.setMaxWidth(WIDTH);
        return place;
    }

    void addTo(SettingsSection card) {
        card.row("Gespräch", "Dieses Modell antwortet dir. Ein schnelles ist hier am angenehmsten.", talkPlace)
                .row("Gründliche Arbeit", "Dieses Modell übernimmt, was mehr Nachdenken braucht. Ohne eines macht das erste alles allein. "
                        + "Ein Klick auf den Stern stellt ein Modell in beiden Listen nach oben.", workPlace);
    }

    /** A star marks a model for both lists and is kept at once, whatever becomes of the page. */
    private void mark(Set<String> names) {
        talk.setFavourites(names);
        work.setFavourites(names);
        worker.execute(() -> settings.saveFavourites(names));
    }

    /** Greyed out while there is nothing to choose from. */
    void usable(boolean on) {
        for (HBox place : List.of(talkPlace, workPlace)) {
            place.getChildren().getFirst().setDisable(!on);
            if (on) Tooltip.uninstall(place, waiting);
            else Tooltip.install(place, waiting);
        }
    }

    /** Asks the service that is stored. */
    void load() {
        ModelSettings.Choice now = settings.get();
        follow(now);
        load(now.address(), now.entry(), answer -> { });
    }

    /**
     * Asks a service for its models, with the key of an entry in KeePass.
     *
     * @param told hears what came of it, on the UI thread
     */
    void load(String address, String entry, Consumer<Answer> told) {
        int mine = ++asked;
        worker.execute(() -> {
            boolean key = false;
            String problem = "";
            List<String> names = List.of();
            try {
                String secret = settings.key(entry);
                key = !secret.isEmpty();
                names = services.models(address, secret);
            } catch (RuntimeException failure) {
                problem = failure.getMessage() == null ? "Der Dienst nennt seine Modelle gerade nicht." : failure.getMessage();
            }
            Answer answer = new Answer(key, problem);
            List<String> offered = names;
            Platform.runLater(() -> {
                if (mine != asked) return;
                offer(offered, answer);
                told.accept(answer);
            });
        });
    }

    private void offer(List<String> names, Answer answer) {
        for (SearchableChoice list : List.of(talk, work)) {
            list.setItems(names);
            list.setNothing(answer.problem().isEmpty() ? "Der Dienst nennt keine Modelle." : answer.problem());
        }
        // Whoever has a key and never chose can simply go on with the recommended ones.
        if (!answer.key() || !stored.model().isBlank()) return;
        recommend(talk, names, ModelSettings.RECOMMENDED_TALK);
        recommend(work, names, ModelSettings.RECOMMENDED_WORK);
    }

    private static void recommend(SearchableChoice list, List<String> offered, List<String> recommended) {
        if (list.getText().isBlank()) list.setText(ModelSettings.recommendedAmong(offered, recommended).stream().findFirst().orElse(""));
    }

    /** Shows what is stored now, unless the user has chosen something else here. */
    private void follow(ModelSettings.Choice now) {
        if (talk.getText().equals(stored.model())) talk.setText(now.model());
        if (work.getText().equals(stored.workModel())) work.setText(now.workModel());
        stored = now;
    }

    /** Keeps the models for the service that is stored. */
    boolean save() {
        ModelSettings.Choice now = settings.get();
        return save(now.address(), now.entry(), now.outsideResearch());
    }

    /**
     * Keeps the models and the service they belong to.
     *
     * @return whether anything changed
     */
    boolean save(String address, String entry, boolean outsideResearch) {
        // What was entered elsewhere meanwhile, for example together with the key, counts unless it was changed here.
        follow(settings.get());
        ModelSettings.Choice wanted = ModelSettings.Choice.of(address, entry, talk.getText(), work.getText(), outsideResearch);
        if (wanted.equals(stored)) return false;
        settings.save(wanted.address(), wanted.entry(), wanted.model(), wanted.workModel(), wanted.outsideResearch(), "");
        stored = wanted;
        return true;
    }
}
