CC = gcc
ENGINE ?= ../../engine/YAHAIRA
CJSON_CFLAGS ?= $(shell pkg-config --cflags libcjson)
CJSON_LIBS ?= $(shell pkg-config --libs libcjson)
CPPFLAGS += -Iinclude -I$(ENGINE)/src $(CJSON_CFLAGS)
CFLAGS ?= -O2 -g
CFLAGS += -std=c11 -Wall -Wextra -Werror -pthread
LDLIBS += $(CJSON_LIBS) -lm -pthread
ifeq ($(OS),Windows_NT)
EXE = .exe
endif
CORE_NAMES = core/yah_hash.c core/yah_types.c io/yah_json.c ecs/yah_vtable.c gameloop/gameloop.c actions/yah_actions.c physics/yah_physics.c game/yah_game.c
CORE = $(addprefix $(ENGINE)/src/api/,$(CORE_NAMES))
SDK = src/ipc.c src/json_utils.c src/protocol.c src/runtime.c src/serializer.c src/async.c src/game_adapter.c
GAME ?= examples/demo_game.c
SDK_EXE = build/yah-sdk$(EXE)
HEADERS = $(wildcard include/*.h $(ENGINE)/src/*.h $(ENGINE)/src/api/*/*.h)
.PHONY: all check clean
all: $(SDK_EXE)
build:
	mkdir -p build
$(SDK_EXE): src/main.c $(SDK) $(GAME) $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) src/main.c $(SDK) $(GAME) $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
build/test_foundation$(EXE): tests/test_foundation.c $(SDK) examples/demo_game.c $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) tests/test_foundation.c $(SDK) examples/demo_game.c $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
build/test_serializer$(EXE): tests/test_serializer.c $(SDK) examples/demo_game.c $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) tests/test_serializer.c $(SDK) examples/demo_game.c $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
check: build/test_foundation$(EXE) build/test_serializer$(EXE)
	./build/test_foundation$(EXE)
	./build/test_serializer$(EXE)
clean:
	rm -rf build

.PHONY: check-async
PYTHON ?= python
check-async: $(SDK_EXE)
	$(PYTHON) tests/test_async.py $(SDK_EXE)

# Separate executable proves that the SDK does not depend on demo rules.
build/yah-fixture$(EXE): src/main.c $(SDK) tests/fixture_game.c $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) src/main.c $(SDK) tests/fixture_game.c $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
.PHONY: check-game
check-game: build/yah-fixture$(EXE)
	$(PYTHON) tests/test_game_boundary.py build/yah-fixture$(EXE)
