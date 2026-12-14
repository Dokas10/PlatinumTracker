"""Deterministic fixture-only Steam provider tests."""

from app.integrations.steam.mock_provider import MockSteamProvider, PILOT_GAMES


def test_library_has_deterministic_pilot_game_fixtures() -> None:
    provider = MockSteamProvider()
    first = provider.get_library()
    second = provider.get_library()

    assert first == second
    assert tuple(game.app_id for game in first.games or ()) == (
        620,
        413150,
        1145360,
        105600,
    )
    assert first.games == PILOT_GAMES
    assert first.data_status == "fixture"
    assert first.fixture_only


def test_achievement_fixtures_are_synthetic_and_deterministic() -> None:
    provider = MockSteamProvider()

    for game in PILOT_GAMES:
        schema = provider.get_achievement_schema(game.app_id)
        progress = provider.get_player_achievements(game.app_id)

        assert schema.data_status == progress.data_status == "fixture"
        assert len(schema.achievements) == len(progress.achievements) == 1
        assert schema.achievements[0].api_name.startswith("FIXTURE_")
        assert schema.achievements[0].api_name == progress.achievements[0].api_name
        assert progress.achievements[0].unlocked is False
        assert schema.fixture_only and progress.fixture_only


def test_unknown_game_is_unavailable_in_fixture_provider() -> None:
    provider = MockSteamProvider()

    assert provider.get_achievement_schema(1).data_status == "unavailable"
    assert provider.get_player_achievements(1).data_status == "unavailable"
