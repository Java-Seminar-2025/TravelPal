package com.travelpal.service;

import com.travelpal.dto.PlaceDescription;
import com.travelpal.entity.Plan;
import com.travelpal.entity.PlanItem;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Short "what you are looking at" descriptions of a plan's stops, written by Gemini.
 *
 * - Generated the first time someone needs it, then saved on the stop and reused (one AI call per stop).
 * - Without Gemini (no API key or mock mode) a clearly marked demo text is returned and saved as model "demo";
 *   it is replaced by a real description as soon as Gemini is set up.
 * - Anyone who can view the plan can read its descriptions.
 */
@Service
@RequiredArgsConstructor
public class PlaceDescriptionService {

    static final String DEMO_MODEL = "demo";
    static final int MAX_LENGTH = 2000;   // the ai_description column (V6)

    static final String INSTRUCTIONS = """
            You are a friendly local tour guide. A traveller is visiting, or about to visit, the place described below.
            Write 3 to 4 short sentences (at most 90 words) in English about what they will see there:
            what the place is, one interesting historical or cultural fact, and one thing to look out for.
            Only use well-known facts. If you do not know this exact place, say briefly what kind of place it
            most likely is from its name and city, and do not invent dates, names or numbers.
            Plain text only: no markdown, no lists, no headings, no greeting.""";

    private final PlanService planService;
    private final GeminiClient gemini;

    /**
     * @throws org.springframework.security.access.AccessDeniedException if the user may not view the plan
     * @throws NoSuchElementException if the plan or the stop doesn't exist
     * @throws AiUnavailableException if Gemini is set up but can't answer right now (nothing is saved then)
     */
    public PlaceDescription describe(UUID planId, UUID itemId, String username) {
        Plan plan = planService.getPlanDetail(planId, username);   // checks the user may view the plan
        PlanItem item = plan.getPlanItems().stream()
                .filter(i -> i.getId().equals(itemId))
                .findFirst()
                .orElseThrow(() -> new NoSuchElementException("Stop " + itemId + " is not part of plan " + planId));

        boolean upgradeDemoText = DEMO_MODEL.equals(item.getAiDescriptionModel()) && gemini.isEnabled();
        if (item.getAiDescription() != null && !upgradeDemoText) {
            return toDto(item, item.getAiDescription(), item.getAiDescriptionModel());
        }

        String text;
        String model;
        if (gemini.isEnabled()) {
            text = gemini.generate(INSTRUCTIONS, prompt(plan, item));   // no database transaction is open during the call
            model = gemini.model();
        } else {
            text = demoText(plan, item);
            model = DEMO_MODEL;
        }
        text = text.length() > MAX_LENGTH ? text.substring(0, MAX_LENGTH - 1) + "…" : text;
        planService.saveAiDescription(planId, itemId, text, model);
        return toDto(item, text, model);
    }

    static String prompt(Plan plan, PlanItem item) {
        StringBuilder prompt = new StringBuilder()
                .append("Place: ").append(item.getName()).append('\n')
                .append("City: ").append(plan.getCity()).append('\n');
        if (item.getLatitude() != null && item.getLongitude() != null) {
            prompt.append(String.format(Locale.ROOT, "Coordinates: %.5f, %.5f%n", item.getLatitude(), item.getLongitude()));
        }
        if (item.getOsmId() != null) {
            prompt.append("OpenStreetMap id: ").append(item.getOsmId()).append('\n');
        }
        return prompt.toString();
    }

    private static String demoText(Plan plan, PlanItem item) {
        return item.getName() + " is one of the stops of this plan in " + plan.getCity() + ". "
                + "(Demo text: an AI-written description of this place appears here once Gemini is set up, "
                + "with GEMINI_API_KEY and API_MOCK=false.)";
    }

    private static PlaceDescription toDto(PlanItem item, String text, String model) {
        return new PlaceDescription(item.getId(), item.getName(), text, model, DEMO_MODEL.equals(model));
    }
}
