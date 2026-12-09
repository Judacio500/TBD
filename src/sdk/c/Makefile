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
HEADERS = $(wildcard include/*.h $(ENGINE)/src/*.h $(ENGINE)/src/api/*/*.h)
.PHONY: all check clean
all: build/yah-sdk$(EXE)
build:
	mkdir -p build
build/yah-sdk$(EXE): src/main.c $(SDK) $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) src/main.c $(SDK) $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
build/test_foundation$(EXE): tests/test_foundation.c $(SDK) $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) tests/test_foundation.c $(SDK) $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
build/test_serializer$(EXE): tests/test_serializer.c $(SDK) $(CORE) $(HEADERS) | build
	$(CC) $(CPPFLAGS) $(CFLAGS) tests/test_serializer.c $(SDK) $(CORE) $(LDFLAGS) $(LDLIBS) -o $@
check: build/test_foundation$(EXE) build/test_serializer$(EXE)
	./build/test_foundation$(EXE)
	./build/test_serializer$(EXE)
clean:
	rm -rf build

.PHONY: check-async
PYTHON ?= python
check-async: build/yah-sdk$(EXE)
	$(PYTHON) tests/test_async.py build/yah-sdk$(EXE)
