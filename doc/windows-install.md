# Installing Viper on Windows

## Download and install software

1. [GitHub Desktop](https://desktop.github.com/) -- Use it for checking out the code.
2. [Git for Windows](https://gitforwindows.org/) -- Bash is needed including all Linux compatibility options (check the box for replacing "find".)

The installation script installs [XAMPP](https://www.apachefriends.org/download.html) with `winget` if `C:\XAMPP` does not exist. The `winget` package is XAMPP 8.2. To use a newer version, install it yourself first: include the "Perl" option during the install (all the other check marks are optional), and install into `C:\XAMPP`. It **must** be installed there to work.

## Instructions

1. Use GitHub Desktop to clone `https://github.com/FRCTeam1073-TheForceTeam/viper.git`. By default it goes in `Documents\GitHub\viper`, which is a fine location.
2. Open Git Bash with "Run as administrator" to get a bash command line. Connecting over SSH with an administrator account works too.
   1. Change to the viper directory: `cd Documents/GitHub/viper`
   1. Run the installation script: `./script/install.sh`
      - It will start by installing software dependencies (like Apache). Windows may ask you to allow the XAMPP installer to make changes.
      - It downloads the Perl module `HTTP::MultiPartParser` from CPAN, so it needs an internet connection.
      - It runs Apache as the `Apache2.4` Windows service, which starts with Windows. This step needs the administrator rights.
      - It adds the `Viper-Apache` Windows firewall rule, so that other devices can connect on ports 80 and 443. This applies on every network that the computer joins.
      - Then it will create a configuration file: `local.conf`.
      - See the [example configuration file](../script/example.conf) for a preview.
   1. Edit the file: `edit local.conf`
      - Most of the defaults are probably fine to start with.
      - Use the documentation comments for guidance about any setting you want to change.
      - Static IP and DHCP settings aren't supported on Windows, so don't try to enable them.
      - Setting up password protection doesn't work on *some* Windows computers. If the installation script hangs when asking for passwords, set `GUEST_USER=""`, `SCOUTING_USER=""`, and
`ADMIN_USER=""` which will disable passwords for the web interface entirely.
1. Run the installation script again to finish up the installation: `./script/install.sh`

## Limitations

Almost everything works on Windows with a few exceptions:

- Bot photo scouting does not work. It uses Image Magick for photo resizing and format conversion. Installation of that isn't yet in these instructions for Windows.
- CGI scripts on Windows have to start with a different first line than on Linux. Because of this, they get copied into place with that alteration. Every time you update a CGI script (or get an updated CGI script from git), you will need to re-run the installation script (or at least `./script/cgi-setup.sh`)

## Other documentation

 - [README](../README.md)
 - [Recommended hardware](hardware.md)
 - [Installing on Linux (Like a Raspberry Pi)](linux-install.md)
 - [Development Environment with Docker](docker-install.md)
 - [Translation and Internationalization](translation.md)
