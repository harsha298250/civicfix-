from typing import List

RECOMMENDATIONS_BY_CATEGORY = {
    "pothole": [
        "Inspect depth and road-base condition.",
        "Measure damaged surface.",
        "Remove loose material.",
        "Prepare affected surface.",
        "Select appropriate patching repair.",
        "Verify repair."
    ],
    "longitudinal_crack": [
        "Inspect crack dimensions.",
        "Check water infiltration.",
        "Assess crack sealing.",
        "Escalate extensive deterioration."
    ],
    "transverse_crack": [
        "Inspect crack dimensions.",
        "Check water infiltration.",
        "Assess crack sealing.",
        "Escalate extensive deterioration."
    ],
    "alligator_crack": [
        "Inspect pavement deterioration.",
        "Assess structural condition.",
        "Consider patching or rehabilitation after site inspection."
    ],
    "open_manhole": [
        "Secure the affected area.",
        "Install warning or temporary protection.",
        "Arrange urgent inspection.",
        "Arrange appropriate cover replacement."
    ],
    "waste_pile": [
        "Assess waste quantity.",
        "Assign sanitation team.",
        "Arrange collection.",
        "Verify clearance."
    ],
}


def get_recommendations(primary_category: str | None) -> List[str]:
    if not primary_category:
        return [
            "Perform manual on-site inspection to verify defect type and severity.",
            "Preliminary AI guidance only — municipal officer decision required."
        ]
    actions = list(RECOMMENDATIONS_BY_CATEGORY.get(primary_category, [
        "Perform manual on-site inspection to verify defect type and severity."
    ]))
    actions.append("Note: Preliminary AI guidance only, not an automatic engineering decision.")
    return actions
