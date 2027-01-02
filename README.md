# VidShare

## Description

This is a website for sharing videos. Just that, no ads, no payments, no whatever.

## Components

### Cloudflare D1 Database
A few tables containing information on users, likes, shares, videos, followers, and comments

### Video
- Format: mp4 format w/ yuv420p pixel format & h264 codec & 4:3 pixel ratio
- Storage: Cloudflare R2 object storage

### Backend 
- Javalin
- Java 25
- Maven

### Cloudflare Worker
For interacting with the Cloudflare D1 and R2 modules

### Auth
A custom made auth using bcrypt for passwords and the "users" database for storing them

### Secure Variables
Environment Variables

### Continued Auth State
JSON Web Tokens from a external dependency

### Webpage Formatting
Thymeleaf for changing fields depending on the page, ex. homepage, video watching page, search page, etc.

### Image Conversion (for profile pictures)
Scrimage webp conversion (an external dependency)

## Supported client sizes (pixels)
- Minimum: 350x350
- Maximum: ∞x∞

## Tested environments
- Firefox 162.0.2 Build #20261218144139 on macOS 15.7.3

## What it works on
Firefox. I recommend testing on a phone for week 10. It must actually run Gecko underneath though, no WebKit secretly being under there (All browsers on iPhone are WebKit run (I think)).

## Links (because a reviewer wanted to see them here)
1. [Link 1](https://video.itsjaz.com) (Works probably)
2. [Link 2](https://vid-share-new.onrender.com) (Always works)

## How to use
1. Go to one of the above links
2. Play a video, search for a video, upload a video, and/or create a account
3. Done! Its not really a game, more of just a tool

## How to test
1. Watch a video (and use the arrow keys to change position and volume)
2. Search the name of a video in the search bar
3. Click on the author name and view their page
4. Create a account
5. Upload a video (takes around 2x the video length to upload, is only because of CPU limitations with render hosting)
6. Watch that video (through the homepage or search bar)

## Screenshots of it working
![Screenshot of the homepage](/homepage-screeny.png)

## Major weekly updates

### Week 3
1. Storage now saves! (Previously on render hosting the databases were wiped on every new startup)
2. There's a new Cloudflare Worker!

### Week 10
1. Mobile support down to 350x350
2. Switched from Spring Boot to Javalin
3. Typescript file support (although no typescript actually made it)
4. Fully working /watch page
5. FFmpeg video conversion so everything is a mp4 with 4:3 ratio
