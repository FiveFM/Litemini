# An X display that nobody sees, for running the game tests without opening windows.
FROM ubuntu:26.04
RUN apt-get update && apt-get install -y --no-install-recommends xvfb && rm -rf /var/lib/apt/lists/*
ENTRYPOINT ["Xvfb", "-ac", "-nolisten", "tcp", "-screen", "0", "1280x720x24"]
CMD [":99"]
