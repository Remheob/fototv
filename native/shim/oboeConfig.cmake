# Oboe aus dem Quellcode statt aus dem AAR
if(NOT TARGET oboe)
  add_subdirectory(${OBOE_SRC} ${CMAKE_BINARY_DIR}/oboe)
  target_include_directories(oboe PUBLIC ${OBOE_SRC}/include)
  add_library(oboe::oboe ALIAS oboe)
endif()
set(oboe_FOUND TRUE)
